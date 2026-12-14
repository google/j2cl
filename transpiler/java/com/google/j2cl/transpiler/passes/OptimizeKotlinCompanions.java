/*
 * Copyright 2024 Google Inc.
 *
 * Licensed under the Apache License, Version 2.0 (the "License"); you may not
 * use this file except in compliance with the License. You may obtain a copy of
 * the License at
 *
 * http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS, WITHOUT
 * WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied. See the
 * License for the specific language governing permissions and limitations under
 * the License.
 */
package com.google.j2cl.transpiler.passes;

import static com.google.common.base.Preconditions.checkState;
import static com.google.common.collect.ImmutableMap.toImmutableMap;
import static com.google.common.collect.MoreCollectors.onlyElement;

import com.google.common.collect.ImmutableList;
import com.google.common.collect.ImmutableMap;
import com.google.common.collect.Iterables;
import com.google.common.collect.Maps;
import com.google.common.collect.Streams;
import com.google.j2cl.common.visitor.NestedTypeTraversal;
import com.google.j2cl.transpiler.ast.AbstractRewriter;
import com.google.j2cl.transpiler.ast.AbstractVisitor;
import com.google.j2cl.transpiler.ast.AstUtils;
import com.google.j2cl.transpiler.ast.BinaryExpression;
import com.google.j2cl.transpiler.ast.CompilationUnit;
import com.google.j2cl.transpiler.ast.DeclaredTypeDescriptor;
import com.google.j2cl.transpiler.ast.Expression;
import com.google.j2cl.transpiler.ast.ExpressionStatement;
import com.google.j2cl.transpiler.ast.Field;
import com.google.j2cl.transpiler.ast.FieldAccess;
import com.google.j2cl.transpiler.ast.FieldDescriptor;
import com.google.j2cl.transpiler.ast.InitializerBlock;
import com.google.j2cl.transpiler.ast.JsInfo;
import com.google.j2cl.transpiler.ast.Method;
import com.google.j2cl.transpiler.ast.MethodCall;
import com.google.j2cl.transpiler.ast.MethodDescriptor;
import com.google.j2cl.transpiler.ast.MethodDescriptor.MethodOrigin;
import com.google.j2cl.transpiler.ast.Node;
import com.google.j2cl.transpiler.ast.Statement;
import com.google.j2cl.transpiler.ast.SuperReference;
import com.google.j2cl.transpiler.ast.ThisOrSuperReference;
import com.google.j2cl.transpiler.ast.Type;
import com.google.j2cl.transpiler.ast.TypeDescriptor;
import com.google.j2cl.transpiler.ast.TypeVariable;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import javax.annotation.Nullable;

/**
 * Optimize Kotlin companion.
 *
 * <p>A companion object that does not extend nor implement any other type will be optimized by
 *
 * <ul>
 *   <li>Converting methods from the companion object to static methods within the enclosing class.
 *   <li>Moving the unique instance field defined within the enclosing class to the companion
 *       object.
 * </ul>
 *
 * <p>This optimization aligns the Kotlin structure closer to the Java model and allows tools like
 * JsTrimmer to remove the companion class reducing the number of files going to JSC.
 *
 * <p>A note about companion object:
 *
 * <p>The following companion object
 *
 * <pre>ex: {@code
 * class EnclosingType {
 *   companion object {
 *     @JvmField var jvmField = 1
 *     var property = 1
 *     const val constantVal = 2
 *
 *     fun nonJvmStaticFun() {}
 *
 *     @JvmStatic
 *     fun jvmStaticFun(s: String): Int { ... }
 *
 *     @JvmStatic
 *     external fun nativeJvmStaticFun(s: String): Int
 *   }
 *  }
 * }</pre>
 *
 * is seen by J2CL as:
 *
 * <pre>{@code
 * class EnclosingType {
 *   class Companion {
 *     public int getProperty(int value) {
 *       return EnclosingType.property;
 *     }
 *
 *     public void setProperty(int value) {
 *       EnclosingType.property = value;
 *     }
 *
 *     public void nonJvmStaticFun() {}
 *
 *     public int jvmStaticFun(String s) { ... }
 *
 *     // for external JvmStatic function, kotlinc move the method on the enclosing type and make it
 *     // static. It also replace the original companion method by a forwarding method, calling the
 *     // native method on the enclosing type.
 *     public int nativeJvmStaticFun(String s) {
 *        return EnclosingType.nativeJvmStaticFun(s);
 *      }
 *   }
 *   // compile-time constant are moved on the enclosing types.
 *   public static final int constantVal = 2
 *
 *   // static field containing the unique instance of the Companion class
 *   public static final Companion Companion;
 *
 *   // JvmField property exposes a public field on the enclosing type. No getter/setter are created
 *   // on the companion class.
 *   public static int jvmField;
 *
 *   // For declared companion property, kotlinc defines a private backing field for the property on
 *   // the enclosing type and creates getter/setter methods on the companion. If the getter/setter
 *   // are annotated with `JvmStatic`, they follow the same rules than normal JvmStatic functions.
 *   private static int property;
 *
 *   static {
 *     Companion = new Companion();
 *     jvmField = 1;
 *     property = 1
 *   }
 *
 *   // for non-external JvmStatic function, kotlinc creates a static method on the enclosing type
 *   // forwarding the call to the companion instance method.
 *   static int foo(String s) {
 *     return Companion.foo(s);
 *   }
 *
 *   // For JNI compatibility, external companion method annotated with JvmStatic are moved to the
 *   // enclosing type.
 *   public native int nativeJvmStaticFun(String s);
 * }
 * }</pre>
 *
 * In J2CL, all companion object properties (including `const val` and `var`) of interfaces are
 * moved to the enclosing interface by the frontend. This differs from Kotlin/JVM, where only
 * immutable properties annotated with @JvmField are moved, and compile-time constants are
 * duplicated.
 */
public class OptimizeKotlinCompanions extends NormalizationPass {
  @Override
  public void applyTo(CompilationUnit compilationUnit) {
    compilationUnit.accept(
        new AbstractVisitor() {
          @Override
          public void exitType(Type type) {
            if (type.getTypeDescriptor().isOptimizableKotlinCompanion()) {
              Type enclosingType = (Type) getParent();
              Field companionInstanceField =
                  enclosingType
                      .streamStaticFields()
                      .filter(f -> isCompanionInstanceField(f.getDescriptor()))
                      .collect(onlyElement());

              rewriteThisReferenceInCompanion(type, companionInstanceField);
              moveCompanionMethodsToEnclosingType(enclosingType, type);
              moveCompanionInstanceFieldToCompanionClass(
                  enclosingType, type, companionInstanceField);
            }

            rewriteCompanionMethodCalls(type);
            rewriteCompanionInstanceFieldReferences(type);
          }
        });
  }

  /**
   * Mark all super method call as static dispatch. Then rewrite all `this` and `super` references
   * in the companion to reference to the unique instance field of the companion.
   */
  private static void rewriteThisReferenceInCompanion(
      Type companion, Field companionInstanceField) {
    companion.accept(
        new AbstractRewriter(NestedTypeTraversal.SKIP) {
          @Override
          public Node rewriteMethodCall(MethodCall methodCall) {
            if (methodCall.getQualifier() instanceof SuperReference) {
              // Mark the super method call as and explicit static dispatch since the SuperReference
              // will be rewritten below.
              return methodCall.toBuilder().setStaticDispatch(true).build();
            }
            return methodCall;
          }
        });

    companion.accept(
        // This intentionally traverses nested types to handle all companion 'this' references,
        // which can occur in nested classes.
        new AbstractRewriter(NestedTypeTraversal.VISIT) {
          @Override
          public Node rewriteThisOrSuperReference(ThisOrSuperReference thisOrSuperReference) {
            if (!thisOrSuperReference
                .getTypeDescriptor()
                .isSameBaseType(companion.getTypeDescriptor())) {
              return thisOrSuperReference;
            }

            return FieldAccess.builderFrom(companionInstanceField).build();
          }
        });
  }

  /**
   * Convert methods from the companion object to static methods within the enclosing class and add
   * a forwarding method on the companion that forwards the call to the newly introduced static
   * method.
   *
   * <p>We need to special case JvmStatic methods. When a companion method is annotated with
   * JvmStatic, KoltinC creates a static forwarding method on the enclosing type for Java interop
   * purpose.
   *
   * <pre>ex: {@code
   * class Foo {
   *   companion object {
   *     @JvmStatic fun foo(s: String): Int { ... }
   *   }
   * }
   * }</pre>
   *
   * is seen here as:
   *
   * <pre>{@code
   * class Foo {
   *   static final Companion Companion = new Companion()
   *   class Companion {
   *     int foo(String s) { ... }
   *   }
   *   static int foo(String s) {
   *     return Companion.foo(s);
   *   }
   * }
   * }</pre>
   *
   * <p>When the JvmStatic function is native, kotlinc move the method on the enclosing type (for
   * JNI compatibility) and creates the forwarding method on the companion. In that particular case
   * we do not have anything to do.
   *
   * <p>For custom `$isInstance` methods, no forwarding method is created on the companion to avoid
   * conflicting with the static `$isInstance` method created later for the companion object.
   */
  private static void moveCompanionMethodsToEnclosingType(Type enclosingType, Type companion) {
    companion.accept(
        new AbstractRewriter(NestedTypeTraversal.SKIP) {
          @Override
          public Node rewriteMethod(Method method) {
            if (method.isConstructor()) {
              return method;
            }

            MethodDescriptor staticMethodDescriptor =
                getCorrespondingStaticMethodDescriptor(method.getDescriptor());

            if (staticMethodDescriptor.isNative()) {
              // This is a native JvmStatic method. The original method has already been moved to
              // the enclosing type and the companion method has been converted to a forwarding
              // method by kotlinc. Nothing needs to be done
              return method;
            }

            // If the companion method is non-native and annotated with JvmStatic, KoltinC created
            // a static forwarding method on the enclosing type. We will replace that method so
            // we need to remove it first.
            enclosingType
                .getMembers()
                .removeIf(m -> m.getDescriptor().equals(staticMethodDescriptor));

            Method staticMethod =
                method.toBuilder().setMethodDescriptor(staticMethodDescriptor).build();
            remapMethodTypeParameters(staticMethod, method.getDescriptor());
            enclosingType.addMember(staticMethod);

            // If the companion method is a custom `$isInstance` method, we do not want to create
            // a forwarding method on the companion to avoid conflicting with the static
            // `$isInstance` method added later.
            if (method.getDescriptor().isCustomIsInstanceMethod()) {
              return null;
            }

            // The companion method is replaced by a method calling the corresponding static method
            // in the enclosing type.
            return AstUtils.createForwardingMethod(
                method.getSourcePosition(),
                /* qualifier= */ null,
                method.getDescriptor(),
                staticMethodDescriptor,
                method.getJsDocDescription());
          }
        });
  }

  /**
   * Rewrites references to the type parameters of {@code originalMethodDescriptor} in {@code
   * method} to the corresponding type parameters of {@code method}.
   *
   * <p>The static method that kotlinc creates for a JvmStatic companion method declares its own
   * copies of the companion method type parameters. When the companion method body is moved to that
   * static method, the type variables referenced in the body must be remapped, otherwise they are
   * out of scope.
   */
  private static void remapMethodTypeParameters(
      Method method, MethodDescriptor originalMethodDescriptor) {
    ImmutableList<TypeVariable> originalTypeParameters =
        originalMethodDescriptor.getTypeParameterTypeDescriptors();
    ImmutableList<TypeVariable> typeParameters =
        method.getDescriptor().getTypeParameterTypeDescriptors();
    if (originalTypeParameters.equals(typeParameters)) {
      // Non-JvmStatic companion methods are moved using a static descriptor derived from the
      // companion method descriptor, so they keep the same type parameters.
      return;
    }
    checkState(originalTypeParameters.size() == typeParameters.size());

    ImmutableMap<TypeVariable, TypeDescriptor> typeParameterMapping =
        Streams.zip(originalTypeParameters.stream(), typeParameters.stream(), Maps::immutableEntry)
            .collect(toImmutableMap(Map.Entry::getKey, Map.Entry::getValue));

    method.accept(
        // Local and anonymous classes declared in the method declare the type parameters of the
        // enclosing method as their own type parameters, so their bodies are consistent and must
        // not be rewritten. Only their uses within the method are remapped.
        new AbstractRewriter(NestedTypeTraversal.SKIP) {
          @Override
          public TypeDescriptor rewriteTypeDescriptor(TypeDescriptor typeDescriptor) {
            return typeDescriptor.specializeTypeVariables(typeParameterMapping);
          }

          @Override
          public MethodDescriptor rewriteMethodDescriptor(MethodDescriptor methodDescriptor) {
            return methodDescriptor.specializeTypeVariables(typeParameterMapping);
          }

          @Override
          public FieldDescriptor rewriteFieldDescriptor(FieldDescriptor fieldDescriptor) {
            return fieldDescriptor.specializeTypeVariables(typeParameterMapping);
          }
        });
  }

  /**
   * Move the companion instance field from enclosing class to the companion class itself.
   *
   * <pre>ex: {@code
   * class Foo {
   *   companion object {
   *   }
   * }
   * }</pre>
   *
   * is seen here as:
   *
   * <pre>{@code
   * class Foo {
   *   static final Companion Companion
   *   static {
   *     Companion = new Companion()
   *   }
   *   class Companion {
   *   }
   * }
   * }</pre>
   *
   * after the pass the field is moved inside the companion class:
   *
   * <pre>{@code
   * class Foo {
   *   class Companion {
   *     static final Companion Companion
   *     static {
   *      Companion = new Companion()
   *     }
   *   }
   * }
   * }</pre>
   */
  private static void moveCompanionInstanceFieldToCompanionClass(
      Type enclosingType, Type companion, Field companionInstanceOnEnclosingType) {
    Field companionInstanceOnCompanion =
        Field.builderFrom(
                getCompanionInstanceFieldOnCompanion(
                    companionInstanceOnEnclosingType.getDescriptor()))
            .setSourcePosition(companionInstanceOnEnclosingType.getSourcePosition())
            .build();
    companion.addMember(companionInstanceOnCompanion);

    enclosingType.getMembers().remove(companionInstanceOnEnclosingType);

    // Koltinc initializes the companion field in a statement inside a static initializer block.
    // Find it and move it to the companion.
    List<Statement> initializers = new ArrayList<>();
    enclosingType
        .streamStaticInitializerBlocks()
        .forEach(si ->
            si.accept(
                new AbstractRewriter(NestedTypeTraversal.SKIP) {
                  @Override
                  public @Nullable Node rewriteExpressionStatement(ExpressionStatement statement) {
                    if (!isFieldInitializer(
                        statement.getExpression(),
                        companionInstanceOnEnclosingType.getDescriptor())) {
                      return statement;
                    }

                    initializers.add(statement);

                    // Remove the statement from the enclosing type initializer.
                    return null;
                  }
                }));

    // We may have emptied out an initializer block so we should clean those up. This doesn't
    // guarantee that we're only cleaning up ones we actually touched, but if it's empty it
    // shouldn't matter anyway.
    enclosingType
        .getMembers()
        .removeIf(
            m ->
                m.isInitializerBlock()
                    && ((InitializerBlock) m).getBody().getStatements().isEmpty());

    Statement initializer = Iterables.getOnlyElement(initializers);
    companion.addStaticInitializerBlock(0, initializer.ensureBlock());
  }

  private static boolean isFieldInitializer(
      Expression expression, FieldDescriptor fieldDescriptor) {
    if (!(expression instanceof BinaryExpression binaryExpression)) {
      return false;
    }

    return binaryExpression.isSimpleAssignment()
        && binaryExpression.getLeftOperand() instanceof FieldAccess leftOperand
        && fieldDescriptor.equals(leftOperand.getTarget());
  }

  /**
   * Convert calls to methods of optimized companion to calls to static methods within the enclosing
   * class.
   */
  private static void rewriteCompanionMethodCalls(Type type) {
    type.accept(
        // Nested types are rewritten on their own.
        new AbstractRewriter(NestedTypeTraversal.SKIP) {
          @Override
          public Node rewriteMethodCall(MethodCall methodCall) {
            if (!methodCall
                .getTarget()
                .getEnclosingTypeDescriptor()
                .isOptimizableKotlinCompanion()) {
              return methodCall;
            }

            Expression qualifier = methodCall.getQualifier();
            if (isCompanionFieldAccess(qualifier)) {
              // Accessing the companion instance field directly does not have side effects, so we
              // can safely remove the qualifier of the static method call.
              qualifier = null;
            }

            return methodCall.toBuilder()
                .setQualifier(qualifier)
                .setTarget(getCorrespondingStaticMethodDescriptor(methodCall.getTarget()))
                .build();
          }
        });
  }

  private static boolean isCompanionFieldAccess(Expression expression) {
    if (!(expression instanceof FieldAccess fieldAccess)) {
      return false;
    }

    return fieldAccess.getQualifier() == null && isCompanionInstanceField(fieldAccess.getTarget());
  }

  private static MethodDescriptor getCorrespondingStaticMethodDescriptor(
      MethodDescriptor companionMethod) {
    DeclaredTypeDescriptor companionEnclosingType =
        companionMethod.getEnclosingTypeDescriptor().getEnclosingTypeDescriptor();

    MethodDescriptor existingStaticMethodDescriptor = null;
    for (MethodDescriptor m : companionEnclosingType.getDeclaredMethodDescriptors()) {
      if (m.isStatic() && m.isSameSignature(companionMethod)) {
        checkState(existingStaticMethodDescriptor == null);
        existingStaticMethodDescriptor = m;
      }
    }

    if (existingStaticMethodDescriptor != null) {
      // There is an existing static method matching the companion method. It means that the
      // companion method is annotated with `JvmStatic`.
      // If a companion method is annotated with both @JvmStatic and JsInterop annotations, only the
      // static method created on the enclosing type retains JsInterop info.
      // Reuse this method to avoid losing JsInterop info.
      return existingStaticMethodDescriptor;
    }

    // The companion method is not annotated with `JvmStatic` create a new descriptor for the static
    // method.
    return companionMethod.transform(
        builder ->
            builder
                .setStatic(true)
                .setOrigin(MethodOrigin.SYNTHETIC_METHOD)
                .setEnclosingTypeDescriptor(companionEnclosingType)
                .setOriginalJsInfo(
                    companionEnclosingType.isNative()
                            || companionEnclosingType.isJsFunctionInterface()
                        ? JsInfo.OVERLAY
                        : JsInfo.NONE));
  }

  /**
   * Field keeping the unique instance of a optimized companion has been moved within the companion
   * class. Rewrite any remaining references to these field accordingly.
   */
  private static void rewriteCompanionInstanceFieldReferences(Type type) {
    type.accept(
        // Nested types are rewritten on their own. rewriteThisReferenceInCompanion does not add
        // references to the instance field in them afterwards, since the frontend already emits
        // references to the companion from nested types as accesses to that field.
        new AbstractRewriter(NestedTypeTraversal.SKIP) {
          @Override
          public Node rewriteFieldAccess(FieldAccess fieldAccess) {
            if (!isCompanionInstanceField(fieldAccess.getTarget())
                || !fieldAccess.getTarget().getTypeDescriptor().isOptimizableKotlinCompanion()) {
              return fieldAccess;
            }

            return fieldAccess.toBuilder()
                .setTarget(getCompanionInstanceFieldOnCompanion(fieldAccess.getTarget()))
                .build();
          }
        });
  }

  private static boolean isCompanionInstanceField(FieldDescriptor f) {
    return f.getName().equals("Companion");
  }

  private static FieldDescriptor getCompanionInstanceFieldOnCompanion(
      FieldDescriptor companionInstanceField) {
    checkState(companionInstanceField.isDeclaration());

    return companionInstanceField.toBuilder()
        .setEnclosingTypeDescriptor(
            (DeclaredTypeDescriptor) companionInstanceField.getTypeDescriptor())
        .setOriginalJsInfo(JsInfo.NONE)
        .build();
  }
}
