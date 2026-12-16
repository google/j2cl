/*
 * Copyright 2021 Google Inc.
 *
 * Licensed under the Apache License, Version 2.0 (the "License"); you may not use this file except
 * in compliance with the License. You may obtain a copy of the License at
 *
 * http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software distributed under the License
 * is distributed on an "AS IS" BASIS, WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express
 * or implied. See the License for the specific language governing permissions and limitations under
 * the License.
 */
package com.google.j2cl.transpiler.passes;

import static com.google.common.base.Preconditions.checkArgument;
import static com.google.common.base.Preconditions.checkState;
import static com.google.common.base.Predicates.not;
import static com.google.common.collect.ImmutableList.toImmutableList;
import static com.google.common.collect.ImmutableSet.toImmutableSet;

import com.google.common.collect.ImmutableList;
import com.google.common.collect.ImmutableSet;
import com.google.common.collect.LinkedHashMultimap;
import com.google.common.collect.SetMultimap;
import com.google.j2cl.common.SourcePosition;
import com.google.j2cl.common.visitor.NestedTypeTraversal;
import com.google.j2cl.transpiler.ast.AbstractRewriter;
import com.google.j2cl.transpiler.ast.AbstractVisitor;
import com.google.j2cl.transpiler.ast.AstUtils;
import com.google.j2cl.transpiler.ast.CompilationUnit;
import com.google.j2cl.transpiler.ast.DeclaredTypeDescriptor;
import com.google.j2cl.transpiler.ast.Expression;
import com.google.j2cl.transpiler.ast.Field;
import com.google.j2cl.transpiler.ast.FieldAccess;
import com.google.j2cl.transpiler.ast.FieldDescriptor;
import com.google.j2cl.transpiler.ast.FieldDescriptor.FieldOrigin;
import com.google.j2cl.transpiler.ast.Invocation;
import com.google.j2cl.transpiler.ast.Method;
import com.google.j2cl.transpiler.ast.NewInstance;
import com.google.j2cl.transpiler.ast.RuntimeMethods;
import com.google.j2cl.transpiler.ast.ThisReference;
import com.google.j2cl.transpiler.ast.Type;
import com.google.j2cl.transpiler.ast.TypeDeclaration;
import com.google.j2cl.transpiler.ast.Variable;
import com.google.j2cl.transpiler.ast.VariableDeclarationExpression;
import com.google.j2cl.transpiler.ast.VariableReference;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** Creates backing fields for captures and rewrites accesses. */
public class ResolveCaptures extends NormalizationPass {

  @Override
  public void applyTo(CompilationUnit compilationUnit) {
    collectCaptures(compilationUnit);
    replaceMutableCapturedVariablesWithReference(compilationUnit);
    declareBackingFields(compilationUnit);
    passCapturesAsConstructorArguments(compilationUnit);
    addConstructorParametersForCaptures(compilationUnit);
    replaceCaptureReferencesWithBackingFields(compilationUnit);
  }

  /** Collects all the variables declared in the compilation unit by their corresponding type. */
  private final SetMultimap<TypeDeclaration, Variable> capturedVariablesByTypeDeclaration =
      LinkedHashMultimap.create();
  /** Maps variables to the types they are declared in. */
  private final Map<Variable, TypeDeclaration> declaringTypeByVariable = new HashMap<>();

  /**
   * Collects information to be able to resolve captures.
   *
   * <p>NOTE: that variable captures need to be explicitly propagated through superclasses and
   * NewInstance expressions, but enclosing instances do not. This is due to the fact that they are
   * materialized as qualifiers by the preceding passes.
   */
  private void collectCaptures(CompilationUnit compilationUnit) {
    // Captures that flow into a type because it instantiates or extends another type. They are
    // applied when they are found and re-applied after the traversal, because the instantiated or
    // extended type might be traversed later and only then reveal its own captures.
    List<CapturePropagation> capturePropagations = new ArrayList<>();

    compilationUnit.accept(
        new AbstractVisitor() {
          /**
           * Used to record the actual state of nested types in the AST at the moment this pass is
           * run.
           *
           * <p>Note that due to transformations that might run before this pass, classes might be
           * added and removed from the nesting structure so we cannot rely on the type model.
           */
          private final Deque<Type> enclosingTypes = new ArrayDeque<>();

          @Override
          public boolean enterType(Type type) {
            enclosingTypes.push(type);
            return true;
          }

          @Override
          public void exitType(Type type) {
            // Propagate captures from supertypes, these need to be threaded in the call to the
            // super constructor.
            // TODO(b/215282471): There is one scenario where some captures might appear in the
            //  supertype after finishing its traversal.
            for (DeclaredTypeDescriptor superType = type.getSuperTypeDescriptor();
                superType != null;
                superType = superType.getSuperTypeDescriptor()) {
              propagateCaptures(superType.getTypeDeclaration());
            }
            checkState(enclosingTypes.pop() == type);
          }

          @Override
          public boolean enterVariable(Variable variable) {
            // Record variable declaration (always occurs before references).
            checkState(
                declaringTypeByVariable.put(variable, getCurrentType().getDeclaration()) == null);
            return true;
          }

          @Override
          public boolean enterVariableReference(VariableReference variableReference) {
            recordCapture(variableReference.getTarget());

            return true;
          }

          @Override
          public boolean enterNewInstance(NewInstance newInstance) {
            // Consider the following scenario:.
            //
            //  class A {
            //    SupplierInt m() {
            //      int i = f();
            //      class Local implements SupplierInt{
            //         int get() { return i; } <-- capture of i occurs here.
            //      }
            //      class UnrelatedLocal {
            //        SupplierInt n() {
            //          return new Local(); <-- there is an *implicit* capture of i here, since when
            //                                  instances of Local are created, their captures need
            //                                  to be passed here to the constructor.
            //      }
            //      return new UnrelatedLocal();
            //  }
            // }
            //
            propagateCaptures(newInstance.getTypeDescriptor().getTypeDeclaration());
            return true;
          }

          private void recordCapture(Variable variable) {
            ResolveCaptures.this.recordCapture(variable, getEnclosingTypeDeclarations());
          }

          /**
           * Records that the types enclosing this point also capture what {@code sourceType}
           * captures, now and once more after the traversal (see {@code capturePropagations}).
           *
           * <p>Consider the following scenario:
           *
           * <pre>{@code
           * Object m(final Object o) {
           *   return new Object() {             // A
           *     Object n() {
           *       return new Object() {         // B
           *         Object x = new Inner();     // B captures `o` implicitly...
           *       };
           *     }
           *     class Inner {                   // ...but Inner is traversed after B.
           *       Object get() { return o; }
           *     }
           *   };
           * }
           * }</pre>
           */
          private void propagateCaptures(TypeDeclaration sourceType) {
            ImmutableList<TypeDeclaration> enclosingTypeDeclarations =
                getEnclosingTypeDeclarations();
            for (Variable variable :
                ImmutableList.copyOf(capturedVariablesByTypeDeclaration.get(sourceType))) {
              ResolveCaptures.this.recordCapture(variable, enclosingTypeDeclarations);
            }
            capturePropagations.add(new CapturePropagation(sourceType, enclosingTypeDeclarations));
          }

          /** Returns the declarations of the enclosing types, innermost first. */
          private ImmutableList<TypeDeclaration> getEnclosingTypeDeclarations() {
            return enclosingTypes.stream().map(Type::getDeclaration).collect(toImmutableList());
          }
        });

    // Apply the propagations again until no new captures are found, so that captures revealed by
    // types traversed after they were instantiated or extended reach every type that needs them.
    boolean changed;
    do {
      changed = false;
      for (CapturePropagation propagation : capturePropagations) {
        for (Variable variable :
            ImmutableList.copyOf(capturedVariablesByTypeDeclaration.get(propagation.sourceType()))) {
          changed |= recordCapture(variable, propagation.enclosingTypes());
        }
      }
    } while (changed);
  }

  /**
   * Records {@code variable} as captured by each of {@code enclosingTypes} (innermost first) until
   * the type that declares it is reached. Returns whether a new capture was recorded.
   */
  private boolean recordCapture(Variable variable, List<TypeDeclaration> enclosingTypes) {
    TypeDeclaration declaringType = declaringTypeByVariable.get(variable);
    boolean changed = false;
    for (TypeDeclaration typeDeclaration : enclosingTypes) {
      if (typeDeclaration.equals(declaringType)) {
        break;
      }
      changed |= capturedVariablesByTypeDeclaration.put(typeDeclaration, variable);
    }
    return changed;
  }

  /**
   * The captures of {@code sourceType} also need to be captured by {@code enclosingTypes}, the
   * types (innermost first) enclosing a place where {@code sourceType} is instantiated or extended.
   */
  private record CapturePropagation(
      TypeDeclaration sourceType, ImmutableList<TypeDeclaration> enclosingTypes) {}

  /**
   * Replaces mutable captured variables with reference variables. e.g., `int x=10; x = 11;` becomes
   * `Ref.OfInt x = createRef(10); x.element = 11;`.
   */
  private void replaceMutableCapturedVariablesWithReference(CompilationUnit compilationUnit) {
    ImmutableSet<Variable> mutableCapturedVariables =
        capturedVariablesByTypeDeclaration.values().stream()
            .filter(not(Variable::isFinal))
            .collect(toImmutableSet());

    if (mutableCapturedVariables.isEmpty()) {
      // Nothing to rewrite.
      return;
    }
    // Maps the variable to the reference variable that will be used to replace it.
    Map<Variable, Variable> referenceVariableByVariable = new LinkedHashMap<>();

    // Rewrite the variable declaration to use the reference variable.
    compilationUnit.accept(
        new AbstractRewriter() {
          @Override
          public VariableDeclarationExpression rewriteVariableDeclarationExpression(
              VariableDeclarationExpression variableDeclarationExpression) {
            Variable originalVariable = variableDeclarationExpression.getVariable();

            if (!mutableCapturedVariables.contains(originalVariable)) {
              return variableDeclarationExpression;
            }

            Expression initialValue =
                variableDeclarationExpression.getInitializer() != null
                    ? variableDeclarationExpression.getInitializer()
                    : originalVariable.getTypeDescriptor().getDefaultValue();

            Expression refWrappingCall =
                RuntimeMethods.createRefWrappingCall(
                    originalVariable.getTypeDescriptor(), initialValue);

            Variable referenceWrapperVariable =
                originalVariable.toBuilder()
                    .setTypeDescriptor(refWrappingCall.getTypeDescriptor())
                    .build();
            checkState(
                referenceVariableByVariable.put(originalVariable, referenceWrapperVariable)
                    == null);

            return VariableDeclarationExpression.builder()
                .setVariable(referenceWrapperVariable)
                .setInitializer(refWrappingCall)
                .build();
          }
        });

    // Rewrite the accesses to the dereferencing of the reference variable.
    compilationUnit.accept(
        new AbstractRewriter() {
          @Override
          public Expression rewriteVariableReference(VariableReference variableReference) {
            Variable originalVariable = variableReference.getTarget();
            if (!mutableCapturedVariables.contains(originalVariable)) {
              return variableReference;
            }
            Variable referenceWrapperVariable = referenceVariableByVariable.get(originalVariable);

            return FieldAccess.builder()
                .setQualifier(referenceWrapperVariable.createReference())
                .setTarget(
                    ((DeclaredTypeDescriptor) referenceWrapperVariable.getTypeDescriptor())
                        .getFieldDescriptor("element"))
                .build();
          }
        });

    // Update the captures map to use the reference variable.
    referenceVariableByVariable.forEach(
        (originalVariable, replacementVariable) -> {
          TypeDeclaration typeDeclaration = declaringTypeByVariable.remove(originalVariable);
          declaringTypeByVariable.put(replacementVariable, typeDeclaration);

          for (TypeDeclaration td : capturedVariablesByTypeDeclaration.keySet()) {
            if (capturedVariablesByTypeDeclaration.containsEntry(td, originalVariable)) {
              capturedVariablesByTypeDeclaration.put(td, replacementVariable);
              capturedVariablesByTypeDeclaration.remove(td, originalVariable);
            }
          }
        });
  }

  /** Declares the backing fields for each captured variable and enclosing instance. */
  private void declareBackingFields(CompilationUnit compilationUnit) {
    compilationUnit.accept(
        new AbstractVisitor() {
          @Override
          public boolean enterType(Type type) {
            createBackingFields(type.getDeclaration());
            for (Variable variable :
                capturedVariablesByTypeDeclaration.get(type.getDeclaration())) {
              type.addMember(
                  Field.builderFrom(
                          getFieldDescriptorForCapture(type.getDeclaration(), variable).toBuilder()
                              .build())
                      .setSourcePosition(type.getSourcePosition())
                      .build());
            }
            if (type.getDeclaration().isCapturingEnclosingInstance()) {
              type.addMember(
                  0,
                  Field.builderFrom(
                          type.getTypeDescriptor().getFieldDescriptorForEnclosingInstance())
                      .setSourcePosition(type.getSourcePosition())
                      .build());
            }
            return true;
          }
        });
  }

  /** Thread captures by passing them as arguments in the constructors. */
  private void passCapturesAsConstructorArguments(CompilationUnit compilationUnit) {
    compilationUnit.accept(
        new AbstractRewriter() {
          @Override
          public Expression rewriteInvocation(Invocation invocation) {
            if (!invocation.getTarget().isConstructor()) {
              return invocation;
            }
            DeclaredTypeDescriptor targetTypeDescriptor =
                invocation.getTarget().getDeclarationDescriptor().getEnclosingTypeDescriptor();
            TypeDeclaration targetTypeDeclaration = targetTypeDescriptor.getTypeDeclaration();

            Set<Variable> captures = capturedVariablesByTypeDeclaration.get(targetTypeDeclaration);
            Expression qualifier = invocation.getQualifier();
            if (captures.isEmpty() && qualifier == null) {
              return invocation;
            }

            // Pass the captured variables.
            Invocation.Builder<?, ?> invocationBuilder = invocation.toBuilder();
            int i = 0;
            for (Variable capture : captures) {
              invocationBuilder.addArgumentAndUpdateDescriptor(
                  i++,
                  capture.createReference(),
                  createParameterMatchingField(
                          getFieldDescriptorForCapture(targetTypeDeclaration, capture))
                      .toParameterDescriptor());
            }

            if (qualifier != null) {
              // Pass the enclosing instance as the first parameter.
              checkArgument(targetTypeDeclaration.isCapturingEnclosingInstance());
              invocationBuilder
                  .addArgumentAndUpdateDescriptor(
                      0,
                      invocation.getQualifier(),
                      createParameterMatchingField(
                              targetTypeDescriptor.getFieldDescriptorForEnclosingInstance())
                          .toParameterDescriptor())
                  .setQualifier(null);
            }
            return invocationBuilder.build();
          }
        });
  }

  /**
   * Declares the parameters that will receive the captures and modifies the constructors to
   * initialize the backing fields.
   */
  private void addConstructorParametersForCaptures(CompilationUnit compilationUnit) {
    compilationUnit.accept(
        new AbstractRewriter() {
          @Override
          public Method rewriteMethod(Method method) {
            if (!method.isConstructor()) {
              return method;
            }

            TypeDeclaration typeDeclaration = getCurrentType().getDeclaration();
            Method.Builder methodBuilder = method.toBuilder();
            boolean isDelegatingConstructor = AstUtils.hasThisCall(method);
            Map<Variable, Variable> parameterByCapturedVariable = new HashMap<>();

            // Declare a parameter for each captured variable and initialize the backing field
            // only if this constructor is not a delegating constructor.
            int i = 0;
            for (Variable variable : capturedVariablesByTypeDeclaration.get(typeDeclaration)) {
              Variable parameter =
                  addParameterAndInitializeBackingField(
                      methodBuilder,
                      i++,
                      getFieldDescriptorForCapture(typeDeclaration, variable),
                      isDelegatingConstructor,
                      // Keep the source position of the original variable to keep the name mapping.
                      variable.getSourcePosition());
              parameterByCapturedVariable.put(variable, parameter);
            }

            Variable enclosingInstanceParameter =
                typeDeclaration.isCapturingEnclosingInstance()
                    ? addParameterAndInitializeBackingField(
                        methodBuilder,
                        0,
                        getCurrentType()
                            .getTypeDescriptor()
                            .getFieldDescriptorForEnclosingInstance(),
                        isDelegatingConstructor,
                        getCurrentType().getSourcePosition())
                    : null;

            replaceCaptureReferencesByParameters(
                method, parameterByCapturedVariable, enclosingInstanceParameter);

            return methodBuilder.build();
          }
        });
  }

  /** Adds a parameter to the constructor and if necessary initializes the backing field. */
  private Variable addParameterAndInitializeBackingField(
      Method.Builder methodBuilder,
      int position,
      FieldDescriptor captureBackingField,
      boolean isDelegatingConstructor,
      SourcePosition sourcePosition) {
    Variable parameter = createParameterMatchingField(captureBackingField);

    // Add the parameter.
    methodBuilder.addParametersAndUpdateDescriptor(position, parameter);
    if (!isDelegatingConstructor) {
      // Assign the parameter to the backing field.
      methodBuilder.addStatement(
          position,
          FieldAccess.builderFrom(captureBackingField)
              .setDefaultInstanceQualifier()
              .build()
              .infixAssign(parameter.createReference())
              .makeStatement(sourcePosition));
    }
    return parameter;
  }

  /**
   * Replaces references to captured variables and enclosing classes by references to the parameters
   * in which the values are passed.
   *
   * <p>Note that in constructors those values are passed as parameters, so there is no need to
   * retrieve the values from the fields.
   */
  private void replaceCaptureReferencesByParameters(
      Method constructor,
      Map<Variable, Variable> parameterByCapturedVariable,
      Variable enclosingInstanceParameter) {
    // References to captured variables or instances that occur in the constructor get
    // replaced by references to the corresponding enclosingInstanceParameter and not their
    // backing field.
    constructor.accept(
        // Do not recurse into types, if a local or anonymous class is defined in a constructor, the
        // captures on that class need to be resolved in its own scope.
        new AbstractRewriter(NestedTypeTraversal.SKIP) {
          @Override
          public VariableReference rewriteVariableReference(VariableReference variableReference) {
            Variable replacement = parameterByCapturedVariable.get(variableReference.getTarget());
            if (replacement != null) {
              return replacement.createReference();
            }
            return variableReference;
          }

          @Override
          public Expression rewriteThisReference(ThisReference thisReference) {
            DeclaredTypeDescriptor currentTypeDescriptor =
                constructor.getDescriptor().getEnclosingTypeDescriptor();
            DeclaredTypeDescriptor targetTypeDescriptor = thisReference.getTypeDescriptor();
            if (currentTypeDescriptor.hasSameRawType(targetTypeDescriptor)) {
              return thisReference;
            }

            Expression outerFieldAccess = enclosingInstanceParameter.createReference();
            return rewriteOuterThisReference(outerFieldAccess, targetTypeDescriptor);
          }
        });
  }

  /**
   * Replaces references for the captured variables and enclosing instances with the corresponding
   * backing fields.
   */
  private void replaceCaptureReferencesWithBackingFields(CompilationUnit compilationUnit) {
    compilationUnit.accept(
        new AbstractRewriter() {
          @Override
          public Expression rewriteVariableReference(VariableReference variableReference) {
            Variable variable = variableReference.getTarget();
            TypeDeclaration declaringType = declaringTypeByVariable.get(variable);
            if (declaringType == null || declaringType.equals(getCurrentType().getDeclaration())) {
              // not a capture.
              return variableReference;
            }

            return FieldAccess.builder()
                .setTarget(
                    getFieldDescriptorForCapture(getCurrentType().getDeclaration(), variable))
                .setQualifier(new ThisReference(getCurrentType().getTypeDescriptor()))
                .build();
          }

          @Override
          public Expression rewriteThisReference(ThisReference thisReference) {
            DeclaredTypeDescriptor currentTypeDescriptor = getCurrentType().getTypeDescriptor();
            // The implicit qualifier is the first class from inner to outer context that has
            // a targetTypeDescriptor supertype.
            DeclaredTypeDescriptor targetTypeDescriptor = thisReference.getTypeDescriptor();
            if (currentTypeDescriptor.hasSameRawType(targetTypeDescriptor)) {
              return thisReference;
            }

            Expression outerFieldAccess = new ThisReference(currentTypeDescriptor);
            return rewriteOuterThisReference(outerFieldAccess, targetTypeDescriptor);
          }
        });
  }

  /**
   * Compute the qualified nested expression to access the outer type descriptor for {@code
   * targetTypeDescriptor} starting from {@code currentExpression},
   */
  private static Expression rewriteOuterThisReference(
      Expression currentExpression, DeclaredTypeDescriptor targetTypeDescriptor) {

    DeclaredTypeDescriptor currentTypeDescriptor =
        (DeclaredTypeDescriptor) currentExpression.getTypeDescriptor();
    while (!currentTypeDescriptor.hasSameRawType(targetTypeDescriptor)) {
      currentExpression =
          FieldAccess.builder()
              .setTarget(currentTypeDescriptor.getFieldDescriptorForEnclosingInstance())
              .setQualifier(currentExpression)
              .build();
      currentTypeDescriptor = currentTypeDescriptor.getEnclosingTypeDescriptor();
    }

    return currentExpression;
  }

  /**
   * The backing fields of the captured variables by their corresponding type.
   *
   * <p>The names of the backing fields of a type depend on all the variables it captures, so they
   * are computed together and recorded here to ensure that every use of a captured variable refers
   * to the same field.
   */
  // TODO(b/570540465): Remove the redundancy with `capturedVariablesByTypeDeclaration`, whose
  //  usages could be replaced by `capturesByTypeDeclaration.get(typeDeclaration).keySet()` if the
  //  inner maps were `LinkedHashMap`s.
  private final Map<TypeDeclaration, Map<Variable, FieldDescriptor>> capturesByTypeDeclaration =
      new HashMap<>();

  /** Returns the FieldDescriptor corresponding to the captured variable. */
  private FieldDescriptor getFieldDescriptorForCapture(
      TypeDeclaration typeDeclaration, Variable capturedVariable) {
    return capturesByTypeDeclaration.get(typeDeclaration).get(capturedVariable);
  }

  /** Creates the FieldDescriptors corresponding to the variables captured by the type. */
  private void createBackingFields(TypeDeclaration typeDeclaration) {
    Map<Variable, FieldDescriptor> fieldDescriptorByCapturedVariable = new HashMap<>();
    Set<String> fieldNames = new HashSet<>();
    for (Variable capturedVariable : capturedVariablesByTypeDeclaration.get(typeDeclaration)) {
      // Distinct captured variables can have the same name, e.g. the temporary variables created
      // by the Kotlin inliner for the parameters of the inlined functions.
      String fieldName = "$captured_" + capturedVariable.getName();
      for (int i = 1; !fieldNames.add(fieldName); i++) {
        fieldName = "$captured_" + capturedVariable.getName() + "$" + i;
      }
      fieldDescriptorByCapturedVariable.put(
          capturedVariable,
          FieldDescriptor.builder()
              .setEnclosingTypeDescriptor(typeDeclaration.toDescriptor())
              .setName(fieldName)
              .setTypeDescriptor(capturedVariable.getTypeDescriptor())
              .setStatic(false)
              .setFinal(true)
              .setOrigin(FieldOrigin.SYNTHETIC_CAPTURE_FIELD)
              .build());
    }
    capturesByTypeDeclaration.put(typeDeclaration, fieldDescriptorByCapturedVariable);
  }

  /** Creates a variable that matches a field definition. */
  private static Variable createParameterMatchingField(FieldDescriptor fieldDescriptor) {
    return Variable.builder()
        .setName(fieldDescriptor.getOrigin().getPrefix() + fieldDescriptor.getName())
        .setTypeDescriptor(fieldDescriptor.getTypeDescriptor())
        .setParameter(true)
        .setFinal(true)
        .build();
  }
}
