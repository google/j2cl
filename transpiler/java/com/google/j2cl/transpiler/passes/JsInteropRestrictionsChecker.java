/*
 * Copyright 2016 Google Inc.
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

import static com.google.common.base.Preconditions.checkArgument;
import static com.google.common.base.Preconditions.checkState;
import static com.google.common.collect.ImmutableList.toImmutableList;
import static com.google.common.collect.ImmutableMap.toImmutableMap;
import static com.google.common.collect.ImmutableSet.toImmutableSet;
import static com.google.common.collect.MoreCollectors.onlyElement;
import static com.google.j2cl.common.StringUtils.capitalize;
import static com.google.j2cl.common.StringUtils.startsWithCamelCase;
import static com.google.j2cl.transpiler.ast.AstUtils.isWasmJsExportedType;

import com.google.common.base.Predicate;
import com.google.common.base.Predicates;
import com.google.common.collect.ImmutableList;
import com.google.common.collect.ImmutableMap;
import com.google.common.collect.ImmutableSet;
import com.google.common.collect.Iterables;
import com.google.common.collect.LinkedHashMultimap;
import com.google.common.collect.Multimap;
import com.google.common.collect.Streams;
import com.google.errorprone.annotations.CanIgnoreReturnValue;
import com.google.errorprone.annotations.FormatMethod;
import com.google.errorprone.annotations.FormatString;
import com.google.j2cl.common.HasSourcePosition;
import com.google.j2cl.common.Problems;
import com.google.j2cl.common.SourcePosition;
import com.google.j2cl.common.visitor.NestedTypeTraversal;
import com.google.j2cl.transpiler.ast.AbstractVisitor;
import com.google.j2cl.transpiler.ast.Annotation;
import com.google.j2cl.transpiler.ast.AnyPattern;
import com.google.j2cl.transpiler.ast.ArrayLiteral;
import com.google.j2cl.transpiler.ast.ArrayTypeDescriptor;
import com.google.j2cl.transpiler.ast.AstUtils;
import com.google.j2cl.transpiler.ast.BinaryExpression;
import com.google.j2cl.transpiler.ast.CastExpression;
import com.google.j2cl.transpiler.ast.DeclaredTypeDescriptor;
import com.google.j2cl.transpiler.ast.Expression;
import com.google.j2cl.transpiler.ast.ExpressionStatement;
import com.google.j2cl.transpiler.ast.Field;
import com.google.j2cl.transpiler.ast.FieldAccess;
import com.google.j2cl.transpiler.ast.FieldDescriptor;
import com.google.j2cl.transpiler.ast.FunctionExpression;
import com.google.j2cl.transpiler.ast.HasAnnotations;
import com.google.j2cl.transpiler.ast.HasJsNameInfo;
import com.google.j2cl.transpiler.ast.HasReadableDescription;
import com.google.j2cl.transpiler.ast.InstanceOfExpression;
import com.google.j2cl.transpiler.ast.IntersectionTypeDescriptor;
import com.google.j2cl.transpiler.ast.Invocation;
import com.google.j2cl.transpiler.ast.JsEnumInfo;
import com.google.j2cl.transpiler.ast.JsMemberType;
import com.google.j2cl.transpiler.ast.JsPropertyAccessorPair;
import com.google.j2cl.transpiler.ast.JsUtils;
import com.google.j2cl.transpiler.ast.Library;
import com.google.j2cl.transpiler.ast.LocalFunctionDeclarationStatement;
import com.google.j2cl.transpiler.ast.Member;
import com.google.j2cl.transpiler.ast.MemberDescriptor;
import com.google.j2cl.transpiler.ast.Method;
import com.google.j2cl.transpiler.ast.MethodCall;
import com.google.j2cl.transpiler.ast.MethodDescriptor;
import com.google.j2cl.transpiler.ast.MethodDescriptor.MethodOrigin;
import com.google.j2cl.transpiler.ast.MethodDescriptor.ParameterDescriptor;
import com.google.j2cl.transpiler.ast.MethodLike;
import com.google.j2cl.transpiler.ast.NewArray;
import com.google.j2cl.transpiler.ast.NewInstance;
import com.google.j2cl.transpiler.ast.NullLiteral;
import com.google.j2cl.transpiler.ast.NumberLiteral;
import com.google.j2cl.transpiler.ast.Pattern;
import com.google.j2cl.transpiler.ast.PatternMatchExpression;
import com.google.j2cl.transpiler.ast.RecordPattern;
import com.google.j2cl.transpiler.ast.Statement;
import com.google.j2cl.transpiler.ast.StringLiteral;
import com.google.j2cl.transpiler.ast.SuperReference;
import com.google.j2cl.transpiler.ast.SwitchCasePattern;
import com.google.j2cl.transpiler.ast.SwitchConstruct;
import com.google.j2cl.transpiler.ast.SwitchExpression;
import com.google.j2cl.transpiler.ast.SwitchStatement;
import com.google.j2cl.transpiler.ast.ThisOrSuperReference;
import com.google.j2cl.transpiler.ast.ThisReference;
import com.google.j2cl.transpiler.ast.Type;
import com.google.j2cl.transpiler.ast.TypeDeclaration;
import com.google.j2cl.transpiler.ast.TypeDeclaration.SourceLanguage;
import com.google.j2cl.transpiler.ast.TypeDescriptor;
import com.google.j2cl.transpiler.ast.TypeDescriptors;
import com.google.j2cl.transpiler.ast.TypeLiteral;
import com.google.j2cl.transpiler.ast.TypeVariable;
import com.google.j2cl.transpiler.ast.Variable;
import com.google.j2cl.transpiler.ast.VariableReference;
import com.google.j2cl.transpiler.passes.ConversionContextVisitor.ContextRewriter;
import java.util.ArrayDeque;
import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Map.Entry;
import java.util.Optional;
import java.util.Queue;
import java.util.Set;
import java.util.function.BiPredicate;
import java.util.function.Function;
import java.util.stream.Stream;
import javax.annotation.Nullable;

/** Checks and throws errors for invalid JsInterop constructs. */
public class JsInteropRestrictionsChecker {

  public static void check(
      Library library,
      Problems problems,
      boolean checkWasmRestrictions,
      boolean checkWasmCustomDescriptorsJsInterop,
      boolean isNullMarkedSupported,
      boolean optimizeAutoValue) {
    new JsInteropRestrictionsChecker(
            problems,
            checkWasmRestrictions,
            checkWasmCustomDescriptorsJsInterop,
            isNullMarkedSupported,
            optimizeAutoValue)
        .checkLibrary(library);
  }

  private final Problems problems;
  private final boolean checkWasmRestrictions;
  private final boolean checkWasmCustomDescriptorsJsInterop;
  private final boolean isNullMarkedSupported;
  private final boolean optimizeAutoValue;
  private boolean wasUnusableByJsWarningReported = false;

  private JsInteropRestrictionsChecker(
      Problems problems,
      boolean checkWasmRestrictions,
      boolean checkWasmCustomDescriptorsJsInterop,
      boolean isNullMarkedSupported,
      boolean optimizeAutoValue) {
    this.problems = problems;
    this.checkWasmRestrictions = checkWasmRestrictions;
    this.checkWasmCustomDescriptorsJsInterop = checkWasmCustomDescriptorsJsInterop;
    this.isNullMarkedSupported = isNullMarkedSupported;
    this.optimizeAutoValue = optimizeAutoValue;
  }

  private void checkLibrary(Library library) {
    library.streamTypes().forEach(this::checkType);

    if (wasUnusableByJsWarningReported) {
      problems.info(
          "Suppress \"[unusable-by-js]\" warnings by adding a "
              + "`@SuppressWarnings(\"unusable-by-js\")` annotation to the corresponding member.");
    }
  }

  private void checkType(Type type) {
    // Note that the checks below that traverse the type do not visit its nested types, since they
    // are checked on their own.
    problems.abortIfCancelled();
    TypeDeclaration typeDeclaration = type.getDeclaration();

    if (!checkWasmRestrictions && !isNullMarkedSupported) {
      if (!checkJSpecifyUsage(typeDeclaration)) {
        return;
      }
    }

    if (!checkWasmRestrictions && optimizeAutoValue) {
      if (!checkAutoValue(type)) {
        return;
      }
    }

    if (checkWasmRestrictions && !typeDeclaration.isNative()) {
      if (!checkNativeTypeSubtype(type)) {
        return;
      }
    }

    if (typeDeclaration.isJsType()) {
      if (!checkJsType(type)) {
        return;
      }
    }

    if (typeDeclaration.isJsEnum()) {
      checkJsEnum(type);
    }

    if (typeDeclaration.isJsEnum() || typeDeclaration.isJsType()) {
      if (!checkNestedNativeType(type)) {
        return;
      }
      checkQualifiedJsName(type);
    }
    problems.abortIfCancelled();

    if (typeDeclaration.isJsFunctionInterface()) {
      checkJsFunction(type);
    } else if (typeDeclaration.isJsFunctionImplementation()) {
      checkJsFunctionImplementation(type);
    } else {
      checkJsFunctionSubtype(type);
      if (checkJsConstructors(type)) {
        checkJsConstructorSubtype(type);
      }
    }

    checkTypeVariables(type);
    checkNameCollisions(type);
    problems.abortIfCancelled();

    for (Member member : type.getMembers()) {
      checkMember(member);
    }
    problems.abortIfCancelled();

    checkAccidentalOverrides(type);

    checkTypeLiteralsAndInstanceOfs(type);
    checkJsEnumUsages(type);
    checkJsFunctionLambdas(type);
    if (checkWasmRestrictions && !checkWasmCustomDescriptorsJsInterop) {
      checkNativeInterfaceLambdas(type);
    }
    checkLocalFunctions(type);
    checkSystemProperties(type);
  }

  private boolean checkJSpecifyUsage(TypeDeclaration typeDeclaration) {
    if (typeDeclaration.isNullMarked()) {
      problems.error("@NullMarked annotation is not supported without enabling static analysis.");
      return false;
    }
    return true;
  }

  private boolean checkAutoValue(Type type) {
    TypeDeclaration typeDeclaration = type.getDeclaration();
    TypeDeclaration superType = typeDeclaration.getSuperTypeDeclaration();
    if (superType == null) {
      return true;
    }

    if ((!AstUtils.isAnnotatedWithAutoValue(superType)
            || AstUtils.isAutoValueGenerated(typeDeclaration))
        && (!AstUtils.isAnnotatedWithAutoValueBuilder(superType)
            || AstUtils.isAutoValueGenerated(typeDeclaration.getEnclosingTypeDeclaration()))
        && (!AstUtils.isAnnotatedWithAutoBuilder(superType)
            || AstUtils.isAutoBuilderGenerated(typeDeclaration))) {
      return true;
    }

    problems.error(
        type.getSourcePosition(),
        "'%s' cannot extend @AutoValue-related class '%s' when AutoValue optimization is enabled."
            + " (Also see https://errorprone.info/bugpattern/ExtendsAutoValue)",
        type.getReadableDescription(),
        superType.getReadableDescription());
    return false;
  }

  private void checkSystemProperties(Type type) {
    type.accept(
        new AbstractVisitor(NestedTypeTraversal.SKIP) {
          @Override
          public void exitMethodCall(MethodCall methodCall) {
            MethodDescriptor target = methodCall.getTarget();
            List<Expression> args = methodCall.getArguments();
            if (AstUtils.isSystemGetPropertyCall(methodCall)
                && !(args.getFirst() instanceof StringLiteral)) {
              problems.error(
                  methodCall.getSourcePosition(),
                  "Method '%s' can only take a string literal as its first parameter",
                  target.getReadableDescription());
            }
          }
        });
  }

  private boolean checkNativeTypeSubtype(Type type) {
    if (type.getDeclaration().isNative()) {
      return true;
    }

    Optional<DeclaredTypeDescriptor> nativeSupertype =
        type.getSuperTypesStream()
            .filter(Predicates.not(this::isAllowedSupertypeOfNonNativeType))
            .findFirst();
    if (nativeSupertype.isPresent()) {
      problems.error(
          type.getSourcePosition(),
          "Non-native type '%s' cannot %s native JsType '%s'.",
          type.getReadableDescription(),
          type.isInterface() || nativeSupertype.get().isClass() ? "extend" : "implement",
          nativeSupertype.get().getReadableDescription());
      return false;
    }

    return true;
  }

  private boolean isAllowedSupertypeOfNonNativeType(DeclaredTypeDescriptor supertype) {
    return !supertype.isNative()
        || (checkWasmCustomDescriptorsJsInterop && supertype.isInterface());
  }

  private void checkJsFunctionLambdas(Type type) {
    type.accept(
        new AbstractVisitor(NestedTypeTraversal.SKIP) {
          @Override
          public void exitFunctionExpression(FunctionExpression functionExpression) {
            if (functionExpression.getTypeDescriptor()
                    instanceof IntersectionTypeDescriptor intersectionTypeDescriptor
                && intersectionTypeDescriptor.getIntersectionTypeDescriptors().stream()
                    .anyMatch(TypeDescriptor::isJsFunctionInterface)) {
              problems.error(
                  functionExpression.getSourcePosition(),
                  "JsFunction lambda can only implement the JsFunction interface.");
            }
          }
        });
  }

  private void checkNativeInterfaceLambdas(Type type) {
    type.accept(
        new AbstractVisitor(NestedTypeTraversal.SKIP) {
          @Override
          public void exitFunctionExpression(FunctionExpression functionExpression) {
            TypeDescriptor typeDescriptor = functionExpression.getTypeDescriptor();
            Stream<TypeDescriptor> functionalInterfaces =
                typeDescriptor instanceof IntersectionTypeDescriptor intersectionTypeDescriptor
                    ? intersectionTypeDescriptor.getIntersectionTypeDescriptors().stream()
                    : Stream.of(typeDescriptor);
            functionalInterfaces
                .filter(TypeDescriptor::isNative)
                .findFirst()
                .ifPresent(nativeInterface ->
                    problems.error(
                        functionExpression.getSourcePosition(),
                        "Lambda cannot implement native JsType interface '%s'.",
                        nativeInterface.getReadableDescription()));
          }
        });
  }

  private void checkLocalFunctions(Type type) {
    type.accept(
        new AbstractVisitor(NestedTypeTraversal.SKIP) {
          @Override
          public void exitLocalFunctionDeclarationStatement(
              LocalFunctionDeclarationStatement localFunction) {
            if (localFunction.getDescriptor().isNative()) {
              problems.error(
                  localFunction.getSourcePosition(),
                  "Local function '%s' cannot be external.",
                  localFunction.getReadableDescription());
            }
          }
        });
  }

  private void checkTypeVariables(Type type) {
    if (getDirectlyDeclaredTypeParameters(type.getDeclaration()).stream()
        .anyMatch(AstUtils::isNonNativeJsEnum)) {
      problems.error(
          type.getSourcePosition(),
          "Type '%s' cannot define a type variable with a JsEnum as a bound.",
          type.getReadableDescription());
    }
  }

  /**
   * Checks that the JsEnum complies with all restrictions.
   *
   * <p>There are three flavors of JsEnum:
   *
   * <ul>
   *   <li>(1) JsEnum that does not customize the value type.
   *   <li>(2) JsEnum that customizes the value type.
   *   <li>(3) native JsEnum.
   * </ul>
   *
   * <pre>
   *       | has value field | has constructor | implements Comparable | can call ordinal() |
   *  (1)  |                 |                 |          x            |        x           |
   *  (2)  |       x         |        x        |                       |                    |
   *  (3)  |       x         |                 |          x            |                    |
   *
   * </pre>
   */
  private void checkJsEnum(Type type) {
    JsEnumInfo jsEnumInfo = type.getTypeDescriptor().getJsEnumInfo();

    if (!type.isEnum()) {
      problems.error(
          type.getSourcePosition(),
          "JsEnum '%s' has to be an enum type.",
          type.getReadableDescription());
      return;
    }

    if (type.getDeclaration().isLocal()) {
      problems.error(
          type.getSourcePosition(),
          "Local enum '%s' cannot be a JsEnum.",
          type.getReadableDescription());
      return;
    }

    if (type.getDeclaration().isJsType()) {
      problems.error(
          type.getSourcePosition(),
          "'%s' cannot be both a JsEnum and a JsType at the same time.",
          type.getReadableDescription());
    }

    boolean hasValueField =
        type.streamFields().map(Field::getDescriptor).anyMatch(AstUtils::isJsEnumCustomValueField);
    if (!hasValueField && jsEnumInfo.hasCustomValue()) {
      problems.error(
          type.getSourcePosition(),
          "Custom-valued JsEnum '%s' does not have a field named 'value'.",
          type.getReadableDescription());
    } else if (hasValueField && !jsEnumInfo.hasCustomValue()) {
      problems.error(
          type.getSourcePosition(),
          "Non-custom-valued JsEnum '%s' cannot have a field named 'value'.",
          type.getReadableDescription());
    }

    if (!type.hasConstructors() && requiresConstructor(type.getDeclaration())) {
      problems.error(
          type.getSourcePosition(),
          "Custom-valued JsEnum '%s' should have a constructor.",
          type.getReadableDescription());
    }

    if (!type.getSuperInterfaceTypeDescriptors().isEmpty()) {
      problems.error(
          type.getSourcePosition(),
          "JsEnum '%s' cannot implement any interface.",
          type.getReadableDescription());
    }

    for (Member member : type.getMembers()) {
      if (member.getDescriptor().isJsOverlay()) {
        // JsOverlays are checked independently.
        continue;
      }
      checkMemberOfJsEnum(type, member);
    }
  }

  private static boolean requiresConstructor(TypeDeclaration typeDeclaration) {
    return typeDeclaration.getJsEnumInfo().hasCustomValue() && !typeDeclaration.isNative();
  }

  private void checkMemberOfJsEnum(Type type, Member member) {
    if (member.isEnumField()) {
      checkJsEnumConstant(type, (Field) member);
    } else if (AstUtils.isJsEnumCustomValueField(member.getDescriptor())) {
      checkJsEnumValueField((Field) member);
    } else if (member.isField() && !member.isStatic()) {
      problems.error(
          member.getSourcePosition(),
          "JsEnum '%s' cannot have instance field '%s'.",
          type.getReadableDescription(),
          member.getReadableDescription());
    } else if (member.isInitializerBlock() && !member.isStatic()) {
      problems.error(
          member.getSourcePosition(),
          "JsEnum '%s' cannot have an instance initializer.",
          type.getReadableDescription());
    } else {
      if (member.isConstructor()) {
        checkJsEnumConstructor(
            (Method) member, AstUtils.getJsEnumValueFieldType(type.getDeclaration()));
      } else if (type.isNative()) {
        checkMustBeJsOverlay(member, "Native JsEnum");
      }
      checkImplementableStatically(member, "JsEnum");
    }
  }

  private static boolean canDefineValueField(TypeDescriptor typeDescriptor) {
    return typeDescriptor.getJsEnumInfo().hasCustomValue();
  }

  private void checkJsEnumConstant(Type type, Field field) {
    if (!field.getInitializer().getTypeDescriptor().isSameBaseType(type.getTypeDescriptor())) {
      problems.error(
          field.getSourcePosition(),
          "JsEnum constant '%s' cannot have a class body.",
          field.getReadableDescription());
      return;
    }

    if (!canDefineValueField(type.getTypeDescriptor())) {
      // Non-custom-valued enum is already invalid if it has a value field,
      // further constant related checking is unnecessary.
      return;
    }

    Expression enumFieldValue = getEnumConstantValue(field);
    if (enumFieldValue != null && enumFieldValue.isAlwaysNull()) {
      // JsEnum values are represented by their underlying value at runtime, so a null constant
      // would be indistinguishable from a null reference.
      problems.error(
          field.getSourcePosition(),
          "Custom-valued JsEnum constant '%s' cannot have a null value.",
          field.getReadableDescription());
      return;
    }
    if (enumFieldValue == null || enumFieldValue.isCompileTimeConstant()) {
      // Integer.MIN_VALUE is considered null in Wasm for int-valued JsEnums.
      // We can check for NumberLiteral here because constant expressions are folded in the
      // frontend.
      if (enumFieldValue instanceof NumberLiteral literal
          && literal.getValue().intValue() == Integer.MIN_VALUE) {
        problems.error(
            field.getSourcePosition(),
            "Custom-valued JsEnum constant '%s' cannot be equal to Integer.MIN_VALUE.",
            field.getReadableDescription());
      }
      return;
    }
    problems.error(
        field.getSourcePosition(),
        "Custom-valued JsEnum constant '%s' cannot have a non-literal value.",
        field.getReadableDescription());
  }

  @Nullable
  private static Expression getEnumConstantValue(Field field) {
    NewInstance initializer = (NewInstance) field.getInitializer();
    List<Expression> arguments = initializer.getArguments();
    if (arguments.size() != 1) {
      // Not a valid initialization. The code will be rejected.
      return null;
    }
    return arguments.getFirst();
  }

  private void checkJsEnumValueField(Field field) {
    FieldDescriptor fieldDescriptor = field.getDescriptor();

    if (!canDefineValueField(fieldDescriptor.getEnclosingTypeDescriptor())) {
      // Non-custom-valued enum is already invalid if it has a value field,
      // further value related checking is unnecessary.
      return;
    }

    TypeDescriptor valueTypeDescriptor = fieldDescriptor.getTypeDescriptor();
    String messagePrefix =
        String.format("Custom-valued JsEnum value field '%s'", field.getReadableDescription());

    if (fieldDescriptor.isStatic()
        || fieldDescriptor.isJsOverlay()
        || fieldDescriptor.isJsMember()) {
      problems.error(
          field.getSourcePosition(),
          "%s cannot be static nor JsOverlay nor JsMethod nor JsProperty.",
          messagePrefix);
    }

    if (!checkJsEnumCustomValueType(valueTypeDescriptor)) {
      String bugMessage = "";
      if (valueTypeDescriptor.isPrimitive()) {
        bugMessage = " (b/295240966)";
      }
      problems.error(
          field.getSourcePosition(),
          "%s cannot have the type '%s'. The only valid value types are 'int' and"
              + " 'java.lang.String'.%s",
          messagePrefix,
          valueTypeDescriptor.getReadableDescription(),
          bugMessage);
    }

    if (field.getInitializer() != null) {
      problems.error(field.getSourcePosition(), "%s cannot have initializer.", messagePrefix);
    }
  }

  private static boolean checkJsEnumCustomValueType(TypeDescriptor valueTypeDescriptor) {
    return TypeDescriptors.isPrimitiveInt(valueTypeDescriptor)
        || TypeDescriptors.isJavaLangString(valueTypeDescriptor);
  }

  private void checkJsEnumConstructor(Method constructor, TypeDescriptor customValueType) {
    TypeDeclaration enclosingTypeDeclaration =
        constructor.getDescriptor().getEnclosingTypeDescriptor().getTypeDeclaration();
    if (!requiresConstructor(enclosingTypeDeclaration)) {
      problems.error(
          constructor.getSourcePosition(),
          "%s cannot have constructor '%s'.",
          capitalize(getReadableDescriptionWithPrefix(enclosingTypeDeclaration)),
          constructor.getReadableDescription());
      return;
    }

    if (checkCustomValuedJsEnumConstructor(constructor, customValueType)) {
      return;
    }
    problems.error(
        constructor.getSourcePosition(),
        "Custom-valued JsEnum constructor '%s' should have one parameter of the value type and its "
            + "body should only be the assignment to the value field.",
        constructor.getReadableDescription());
  }

  /**
   * Custom valued JsEnums must have exactly one constructor of the following form:
   *
   * <pre>{@code
   * JsEnumType(CustomValueType parameter) {
   *   this.value = parameter;
   * }
   * }</pre>
   */
  private static boolean checkCustomValuedJsEnumConstructor(
      Method constructor, TypeDescriptor customValueType) {
    MethodDescriptor constructorDescriptor = constructor.getDescriptor();
    // Check that the parameter to the constructor is consistent with the custom value type.
    if (constructorDescriptor.getParameterDescriptors().size() != 1
        || !constructorDescriptor
            .getParameterDescriptors()
            .getFirst()
            .getTypeDescriptor()
            .isSameBaseType(customValueType)) {
      // Method declaration is invalid.
      return false;
    }

    List<Statement> statements = constructor.getBody().getStatements();
    if (AstUtils.hasSuperCall(constructor)) {
      // Skip the super call to the java.lang.Enum constructor, which is synthesized by the frontend
      // as the first statement.
      statements = statements.subList(1, statements.size());
    }

    // Verify that the body only contains the assignment to the custom value field.
    return statements.size() == 1
        && checkJsEnumConstructorStatement(
            constructorDescriptor.getEnclosingTypeDescriptor(),
            statements.getFirst(),
            constructor.getParameters().getFirst());
  }

  /**
   * Checks that the only statement in a custom valued JsEnum is of the form:
   *
   * <pre>{@code
   * this.value = parameter;
   * }</pre>
   */
  private static boolean checkJsEnumConstructorStatement(
      DeclaredTypeDescriptor typeDescriptor, Statement statement, Variable valueParameter) {
    if (!(statement instanceof ExpressionStatement expressionStatement)) {
      return false;
    }
    Expression expression = expressionStatement.getExpression();
    if (!(expression instanceof BinaryExpression binaryExpression)) {
      return false;
    }

    if (!binaryExpression.isSimpleAssignment()
        || !(binaryExpression.getRightOperand() instanceof VariableReference variableReference)
        || !(binaryExpression.getLeftOperand() instanceof FieldAccess lhs)) {
      return false;
    }

    Variable variable = variableReference.getTarget();
    return (lhs.getQualifier() == null || lhs.getQualifier() instanceof ThisReference)
        && lhs.getTarget().isMemberOf(typeDescriptor)
        && AstUtils.isJsEnumCustomValueField(lhs.getTarget())
        && variable == valueParameter;
  }

  private void checkJsEnumUsages(Type type) {
    checkJsEnumMethodCalls(type);
    checkJsEnumConversions(type);
    checkJsEnumParameterizations(type);
    checkJsEnumValueFieldAssignment(type);
    checkJsEnumSwitchUsage(type);
    checkJsEnumLambdas(type);
    checkJsEnumOverrides(type);
  }

  private void checkJsEnumMethodCalls(Type type) {
    type.accept(
        new AbstractVisitor(NestedTypeTraversal.SKIP) {
          @Override
          public void exitMethodCall(MethodCall methodCall) {
            MethodDescriptor target = methodCall.getTarget();

            TypeDescriptor qualifierTypeDescriptor =
                target.isInstanceMember()
                    ? methodCall.getQualifier().getTypeDescriptor()
                    : target.getEnclosingTypeDescriptor();
            if (!qualifierTypeDescriptor.isJsEnum()) {
              // If the actual target of the method is not a JsEnum, nothing to check.
              return;
            }

            if (target.getEnclosingTypeDescriptor().isJsEnum()
                && target.getOrigin() != MethodOrigin.IMPLICIT_ENUM_METHOD) {
              // Methods declared by the user in JsEnum are callable.
              return;
            }

            if (target.isOrOverridesJavaLangObjectMethod()) {
              return;
            }

            String messagePrefix = "JsEnum ";

            String targetMethodSignature = target.getDeclarationDescriptor().getSignature();
            if (targetMethodSignature.equals("compareTo(java.lang.Enum)")) {
              if (qualifierTypeDescriptor.getJsEnumInfo().supportsComparable()) {
                return;
              }
              // Customize the message to give a better idea why compareTo() is forbidden.
              messagePrefix = getTypeKindDescription(qualifierTypeDescriptor);
            }
            if (targetMethodSignature.equals("ordinal()")) {
              if (qualifierTypeDescriptor.getJsEnumInfo().supportsOrdinal()) {
                return;
              }
              // Customize the message to give a better idea why ordinal() is forbidden.
              messagePrefix = getTypeKindDescription(qualifierTypeDescriptor);
            }

            String bugMessage = "";
            if (targetMethodSignature.equals("values()")) {
              bugMessage = " (b/118228329)";
            }

            problems.error(
                methodCall.getSourcePosition(),
                "%s'%s' does not support '%s'.%s",
                capitalize(messagePrefix),
                qualifierTypeDescriptor.getReadableDescription(),
                target.getReadableDescription(),
                bugMessage);
          }
        });
  }

  /**
   * Checks conversions of JsEnums and JsEnum arrays.
   *
   * <p>There are two separate concerns:
   *
   * <ul>
   *   <li>JsEnum values are boxed when needed, but they are not {@code Enum}s (nor {@code
   *       Comparable} if they are not comparable), hence they cannot be used as such. Since this is
   *       about how the value is used, it is checked against the inferred (specialized) types.
   *   <li>Non-native JsEnum arrays hold unboxed values that cannot be converted, hence they can
   *       only be used where the erased type has the same representation. Since this is about the
   *       runtime representation, it is checked against the runtime types.
   * </ul>
   */
  private void checkJsEnumConversions(Type type) {
    type.accept(
        new ConversionContextVisitor(
            NestedTypeTraversal.SKIP,
            new ContextRewriter() {
              @Override
              public Expression rewriteTypeConversionContext(
                  TypeDescriptor inferredTypeDescriptor,
                  TypeDescriptor runtimeTypeDescriptor,
                  Expression expression) {
                checkJsEnumConversion(
                    inferredTypeDescriptor, runtimeTypeDescriptor, expression, "assigned to");
                return expression;
              }

              @Override
              public Expression rewriteStringContext(Expression expression) {
                TypeDescriptor javaLangObject = TypeDescriptors.get().javaLangObject;
                checkJsEnumConversion(javaLangObject, javaLangObject, expression, "assigned to");
                return expression;
              }

              @Override
              public Expression rewriteCastContext(CastExpression castExpression) {
                // Casts to supertypes are always allowed, so they need to be checked as well, e.g.
                // `(Enum<?>) MyJsEnum.A`.
                TypeDescriptor castTypeDescriptor = castExpression.getCastTypeDescriptor();
                checkJsEnumConversion(
                    castTypeDescriptor,
                    castTypeDescriptor,
                    castExpression.getExpression(),
                    "cast to");
                return castExpression;
              }

              @Override
              public Expression rewriteUncheckedCastContext(CastExpression castExpression) {
                return rewriteCastContext(castExpression);
              }

              @Override
              public Expression rewriteMemberQualifierContext(
                  TypeDescriptor inferredTypeDescriptor,
                  TypeDescriptor runtimeTypeDescriptor,
                  Expression qualifierExpression) {
                // Members accessed on JsEnum values are checked in checkJsEnumMethodCalls.
                if (!(qualifierExpression instanceof NullLiteral)
                    && isDisallowedArrayConversion(
                        runtimeTypeDescriptor, qualifierExpression.getTypeDescriptor())) {
                  problems.error(
                      getSourcePosition(),
                      "Cannot access member of %s with %s.",
                      getReadableDescriptionWithPrefix(runtimeTypeDescriptor),
                      getReadableDescriptionWithPrefix(qualifierExpression.getTypeDescriptor()));
                }
                return qualifierExpression;
              }

              @Override
              public Expression rewriteVarargsParameterContext(
                  ParameterDescriptor inferredParameterDescriptor,
                  ParameterDescriptor runtimeParameterDescriptor,
                  Expression argument) {
                // TODO(b/582202056): Remove once varargs packaging is fixed.
                // Varargs packaging is decided by runtime assignability, so an array passed as the
                // varargs array, e.g. `NativeEnum[]` passed to `Enum<?>...`, is wrongly packaged as
                // the only vararg. An array that is not assignable to the component type cannot be
                // a vararg, so check it only as passed directly and not also as a vararg.
                if (argument instanceof ArrayLiteral arrayLiteral
                    && arrayLiteral.getValueExpressions().size() == 1) {
                  Expression vararg = arrayLiteral.getValueExpressions().getFirst();
                  TypeDescriptor varargTypeDescriptor = vararg.getTypeDescriptor();
                  if (varargTypeDescriptor.isArray()
                      && !varargTypeDescriptor.isAssignableTo(
                          arrayLiteral.getTypeDescriptor().getComponentTypeDescriptor())) {
                    checkJsEnumConversion(
                        inferredParameterDescriptor.getTypeDescriptor(),
                        runtimeParameterDescriptor.getTypeDescriptor(),
                        vararg,
                        "assigned to");
                    return argument;
                  }
                }
                return super.rewriteVarargsParameterContext(
                    inferredParameterDescriptor, runtimeParameterDescriptor, argument);
              }

              private void checkJsEnumConversion(
                  TypeDescriptor inferredToTypeDescriptor,
                  TypeDescriptor runtimeToTypeDescriptor,
                  Expression expression,
                  String conversion) {
                if (expression instanceof NullLiteral) {
                  // NullLiteral is typed as Object until a later normalization pass.
                  return;
                }
                // TODO(b/65465035): When source position is tracked at the expression level,
                // the error reporting here should include source position.
                checkJsEnumTypeConversion(
                    inferredToTypeDescriptor,
                    runtimeToTypeDescriptor,
                    expression.getTypeDescriptor(),
                    conversion,
                    getSourcePosition());
              }
            }));

    checkPatternMatching(
        type,
        (toTypeDescriptor, fromTypeDescriptor, sourcePosition) -> {
          if (AstUtils.isNonNativeJsEnumArray(toTypeDescriptor)
              || (checkWasmRestrictions && toTypeDescriptor.isNativeJsArray())) {
            // Pattern matching against JsEnum arrays (and native JsType arrays in Wasm) is already
            // rejected, no need to check for more errors.
            return;
          }
          // The type of the pattern is both the inferred and the runtime target of the conversion.
          checkJsEnumTypeConversion(
              toTypeDescriptor,
              toTypeDescriptor,
              fromTypeDescriptor,
              "pattern matched against",
              sourcePosition);
        });
  }

  private void checkJsEnumTypeConversion(
      TypeDescriptor inferredToTypeDescriptor,
      TypeDescriptor runtimeToTypeDescriptor,
      TypeDescriptor fromTypeDescriptor,
      String conversion,
      SourcePosition sourcePosition) {
    if (isDisallowedJsEnumConversion(inferredToTypeDescriptor, fromTypeDescriptor)) {
      String prefix = "";
      if (fromTypeDescriptor.isJsEnum()) {
        prefix =
            TypeDescriptors.isJavaLangComparable(inferredToTypeDescriptor.toRawTypeDescriptor())
                ? getTypeKindDescription(fromTypeDescriptor)
                : "JsEnum ";
      }
      problems.error(
          sourcePosition,
          "%s'%s' cannot be %s '%s'.",
          capitalize(prefix),
          fromTypeDescriptor.getReadableDescription(),
          conversion,
          inferredToTypeDescriptor.getReadableDescription());
    } else if (isDisallowedArrayConversion(runtimeToTypeDescriptor, fromTypeDescriptor)) {
      problems.error(
          sourcePosition,
          "%s cannot be %s %s.",
          capitalize(getReadableDescriptionWithPrefix(fromTypeDescriptor)),
          conversion,
          getReadableDescriptionWithPrefix(runtimeToTypeDescriptor));
    } else if (isDisallowedArrayConversion(inferredToTypeDescriptor, fromTypeDescriptor)) {
      problems.error(
          sourcePosition,
          "%s cannot be %s %s.",
          capitalize(getReadableDescriptionWithPrefix(fromTypeDescriptor)),
          conversion,
          getReadableDescriptionWithPrefix(inferredToTypeDescriptor));
    }
  }

  private void checkJsEnumParameterizations(Type type) {
    checkAllowedTypes(
        type,
        (declaredTypeDescriptor, inferredTypeDescriptor) ->
            // JsEnums are not Enums at runtime (and not Comparable if they are not comparable), so
            // type parameters bounded by those types cannot be specialized to JsEnums, e.g.
            // `EnumSet<MyJsEnum>` or `<T extends Enum<T>> T valueOf(Class<T>, String)`.
            ((declaredTypeDescriptor.isTypeVariable() || declaredTypeDescriptor.isIntersection())
                    && isDisallowedJsEnumConversion(declaredTypeDescriptor, inferredTypeDescriptor))
                // Arrays whose runtime representation differs from the declared type cannot be
                // specialized (e.g. `List<MyJsEnum[]>` or `T[]` specialized to a native JS array in
                // Wasm).
                || isDisallowedArrayConversion(declaredTypeDescriptor, inferredTypeDescriptor),
        /* disallowedTypeDescription= */ "type");
  }

  private static boolean isDisallowedJsEnumConversion(
      TypeDescriptor toTypeDescriptor, TypeDescriptor fromTypeDescriptor) {
    return isDisallowedJsEnumConversion(
        toTypeDescriptor, fromTypeDescriptor, /* seenTypeVariables= */ ImmutableSet.of());
  }

  private static boolean isDisallowedJsEnumConversion(
      TypeDescriptor toTypeDescriptor,
      TypeDescriptor fromTypeDescriptor,
      ImmutableSet<TypeVariable> seenTypeVariables) {
    if (toTypeDescriptor instanceof TypeVariable typeVariable) {
      if (seenTypeVariables.contains(typeVariable.toDeclaration())) {
        return false;
      }
      // Track seen type variables since bounds can be recursive (e.g. `T extends Comparable<? super
      // T>`).
      ImmutableSet<TypeVariable> newSeenTypeVariables =
          ImmutableSet.<TypeVariable>builder()
              .addAll(seenTypeVariables)
              .add(typeVariable.toDeclaration())
              .build();
      // The value needs to be assignable to both the lower bound if there is one (e.g. `? super T`)
      // and the upper bound.
      TypeDescriptor lowerBound = typeVariable.getLowerBoundTypeDescriptor();
      return (lowerBound != null
              && isDisallowedJsEnumConversion(lowerBound, fromTypeDescriptor, newSeenTypeVariables))
          || isDisallowedJsEnumConversion(
              typeVariable.getUpperBoundTypeDescriptor(), fromTypeDescriptor, newSeenTypeVariables);
    }

    if (toTypeDescriptor instanceof IntersectionTypeDescriptor intersectionTypeDescriptor) {
      // The value will be used as each of the types in the intersection, e.g. the bound in
      // `<T extends Object & Comparable<? super T>> T max(Collection<? extends T>)`.
      return intersectionTypeDescriptor.getIntersectionTypeDescriptors().stream()
          .anyMatch(t -> isDisallowedJsEnumConversion(t, fromTypeDescriptor, seenTypeVariables));
    }

    if (toTypeDescriptor instanceof ArrayTypeDescriptor toArrayTypeDescriptor
        && !AstUtils.isNonNativeJsEnumArray(toArrayTypeDescriptor)) {
      // Arrays are covariant, so the values in the array flow into the component type, e.g.
      // `NativeEnum[]` to `Enum<?>[]`. Non-native JsEnum arrays are checked separately since they
      // can't be assigned to arrays of other types.
      TypeDescriptor fromArrayTypeDescriptor =
          fromTypeDescriptor instanceof TypeVariable fromTypeVariable
              // A value of a type variable is used as its upper bound, which can be an array for
              // captures, e.g. the type of `l.get(0)` with `l` of type
              // `List<? extends NativeEnum[]>`.
              ? fromTypeVariable.getUpperBoundTypeDescriptor()
              : fromTypeDescriptor;
      return fromArrayTypeDescriptor instanceof ArrayTypeDescriptor fromArray
          && !AstUtils.isNonNativeJsEnumArray(fromArray)
          && isDisallowedJsEnumConversion(
              toArrayTypeDescriptor.getComponentTypeDescriptor(),
              fromArray.getComponentTypeDescriptor(),
              seenTypeVariables);
    }

    if (!fromTypeDescriptor.isJsEnum()) {
      return hasDisallowedTypeArgument(
          toTypeDescriptor,
          fromTypeDescriptor,
          (to, from) -> isDisallowedJsEnumConversion(to, from, seenTypeVariables));
    }

    TypeDescriptor targetRawTypeDescriptor = toTypeDescriptor.toRawTypeDescriptor();
    if (targetRawTypeDescriptor.isJsEnum()) {
      // Conversions between different JsEnums never succeed. They can only be written as casts in
      // Kotlin, which allows them with a warning.
      return !targetRawTypeDescriptor.hasSameRawType(fromTypeDescriptor);
    }

    if (TypeDescriptors.isJavaLangObject(targetRawTypeDescriptor)
        || TypeDescriptors.isJavaIoSerializable(targetRawTypeDescriptor)) {
      // Assignment to Object or Serializable is allowed.
      return false;
    }

    if (TypeDescriptors.isJavaLangComparable(targetRawTypeDescriptor)
        && fromTypeDescriptor.getJsEnumInfo().supportsComparable()) {
      return false;
    }

    return true;
  }

  /**
   * Returns true if assigning a value of type {@code fromTypeDescriptor} to {@code
   * toTypeDescriptor} would let values flow through wildcards into types disallowed by {@code
   * isDisallowedConversion}, e.g. assigning {@code ArrayList<MyJsEnum>} to {@code List<? extends
   * Enum<?>>} or {@code Comparator<Enum<?>>} to {@code Comparator<? super MyJsEnum>}.
   */
  private static boolean hasDisallowedTypeArgument(
      TypeDescriptor toTypeDescriptor,
      TypeDescriptor fromTypeDescriptor,
      BiPredicate<TypeDescriptor, TypeDescriptor> isDisallowedConversion) {
    if (!(toTypeDescriptor instanceof DeclaredTypeDescriptor toDeclaredTypeDescriptor)) {
      return false;
    }
    for (DeclaredTypeDescriptor toSupertype :
        toDeclaredTypeDescriptor.getAllSuperTypesIncludingSelf()) {
      if (!toSupertype.hasTypeArguments()) {
        continue;
      }
      DeclaredTypeDescriptor fromSupertype =
          fromTypeDescriptor.findSupertype(toSupertype.getTypeDeclaration());
      if (fromSupertype != null
          && Streams.zip(
                  toSupertype.getTypeArgumentDescriptors().stream(),
                  fromSupertype.getTypeArgumentDescriptors().stream(),
                  (toArg, fromArg) ->
                      isDisallowedTypeArgument(toArg, fromArg, isDisallowedConversion))
              .anyMatch(Boolean::booleanValue)) {
        return true;
      }
    }
    return false;
  }

  private static boolean isDisallowedTypeArgument(
      TypeDescriptor toTypeArgument,
      TypeDescriptor fromTypeArgument,
      BiPredicate<TypeDescriptor, TypeDescriptor> isDisallowedConversion) {
    // Values only flow between different type arguments through wildcards. Unbounded wildcards are
    // skipped since they only imply the bound of the type parameter, which is checked where the
    // type is parameterized.
    if (!(toTypeArgument instanceof TypeVariable wildcard)
        || !wildcard.isWildcard()
        || wildcard.isUnbound()) {
      return false;
    }
    TypeDescriptor lowerBound = wildcard.getLowerBoundTypeDescriptor();
    if (lowerBound != null) {
      // `? super L`: values of type L flow into the type argument.
      return isDisallowedConversion.test(fromTypeArgument, lowerBound);
    }
    // `? extends U`: values of the type argument flow into U.
    return isDisallowedConversion.test(wildcard.getUpperBoundTypeDescriptor(), fromTypeArgument);
  }

  private boolean isDisallowedArrayConversion(
      TypeDescriptor toTypeDescriptor, TypeDescriptor fromTypeDescriptor) {
    return isDisallowedJsEnumArrayConversion(toTypeDescriptor, fromTypeDescriptor)
        || isDisallowedNativeJsArrayConversion(toTypeDescriptor, fromTypeDescriptor);
  }

  private boolean isDisallowedNativeJsArrayConversion(
      TypeDescriptor toTypeDescriptor, TypeDescriptor fromTypeDescriptor) {
    if (!checkWasmRestrictions) {
      return false;
    }
    // In Wasm, native JS arrays are JS Array objects (externref), whereas Java arrays are Wasm GC
    // structs (WasmArray), so conversions between them are not valid.
    TypeDescriptor rawTo = toTypeDescriptor.toRawTypeDescriptor();
    TypeDescriptor rawFrom = fromTypeDescriptor.toRawTypeDescriptor();
    if (rawTo.isArray() && rawFrom.isArray()) {
      return rawTo.isNativeJsArray() != rawFrom.isNativeJsArray();
    }
    return hasDisallowedTypeArgument(
        toTypeDescriptor, fromTypeDescriptor, this::isDisallowedNativeJsArrayConversion);
  }

  private static boolean isDisallowedJsEnumArrayConversion(
      TypeDescriptor toTypeDescriptor, TypeDescriptor fromTypeDescriptor) {
    // JsEnum arrays cannot be converted to or from Object, Object[], T[], etc.; only arrays with
    // the same runtime representation are compatible.
    return (AstUtils.isNonNativeJsEnumArray(fromTypeDescriptor)
            || AstUtils.isNonNativeJsEnumArray(toTypeDescriptor))
        && !haveSameJsEnumArrayRepresentation(toTypeDescriptor, fromTypeDescriptor);
  }

  /**
   * Returns true if both types are non-native JsEnum arrays that erase to the same type (e.g.
   * {@code MyJsEnum[]} and {@code T[]} with {@code T extends MyJsEnum}), hence their elements have
   * the same runtime representation.
   */
  private static boolean haveSameJsEnumArrayRepresentation(
      TypeDescriptor typeDescriptor, TypeDescriptor otherTypeDescriptor) {
    return AstUtils.isNonNativeJsEnumArray(typeDescriptor)
        && AstUtils.isNonNativeJsEnumArray(otherTypeDescriptor)
        && typeDescriptor.hasSameRawType(otherTypeDescriptor);
  }

  private void checkJsEnumSwitchUsage(Type type) {
    type.accept(
        new AbstractVisitor(NestedTypeTraversal.SKIP) {
          @Override
          public void exitSwitchExpression(SwitchExpression switchExpression) {
            checkSwitchOnNativeJsEnumHasDefault(switchExpression);
          }

          @Override
          public void exitSwitchStatement(SwitchStatement switchStatement) {
            checkSwitchOnNativeJsEnumHasDefault(switchStatement);
          }

          private void checkSwitchOnNativeJsEnumHasDefault(SwitchConstruct<?> switchConstruct) {
            TypeDescriptor switchOnType =
                switchConstruct.getExpression().getTypeDescriptor().toRawTypeDescriptor();
            if (!switchOnType.isJsEnum()
                || !switchOnType.isNative()
                || switchConstruct.hasDefaultCase()) {
              return;
            }

            String message =
                "Switch on native JsEnum '%s' should have an explicit default branch. %s";
            String suggestedChange =
                switch (switchConstruct) {
                  case SwitchExpression unused ->
                      """
                      Add a default branch like:
                        // Present for potential version skew with native JsEnums.
                        default -> ...\
                      """;
                  case SwitchStatement unused ->
                      """
                      Add a default branch like:
                        default: // Present for potential version skew with native JsEnums.
                          ...\
                      """;
                  default -> throw new AssertionError();
                };
            problems.error(
                switchConstruct.getSourcePosition(),
                message,
                switchOnType.getReadableDescription(),
                suggestedChange);
          }
        });
  }

  private void checkJsEnumLambdas(Type type) {
    type.accept(
        new AbstractVisitor(NestedTypeTraversal.SKIP) {
          @Override
          public void exitFunctionExpression(FunctionExpression functionExpression) {
            SourcePosition sourcePosition = functionExpression.getSourcePosition();
            if (sourcePosition == SourcePosition.NONE) {
              sourcePosition = getSourcePosition();
            }
            MethodDescriptor functionalMethod = functionExpression.getDescriptor();
            switch (functionExpression.getTypeDescriptor()) {
              case IntersectionTypeDescriptor intersectionTypeDescriptor -> {
                if (hasJsEnumInAbstractMethods(intersectionTypeDescriptor)) {
                  // Lambdas with intersection types are lowered through the first functional
                  // interface (b/360407114), which gets the JsEnum boxing wrong when the methods of
                  // the other interfaces use JsEnums. JsEnums nested in other types, e.g. in
                  // `List<MyJsEnum>`, are not affected since they are always boxed, and their
                  // conversions are checked as in other lambdas.
                  problems.error(sourcePosition, "JsEnum lambda cannot have an intersection type.");
                } else {
                  for (TypeDescriptor typeDescriptor :
                      intersectionTypeDescriptor.getIntersectionTypeDescriptors()) {
                    checkFunctionalMethodOverrides(
                        functionalMethod, (DeclaredTypeDescriptor) typeDescriptor, sourcePosition);
                  }
                }
              }
              case DeclaredTypeDescriptor declaredTypeDescriptor -> {
                if (declaredTypeDescriptor.hasTypeArguments()) {
                  checkFunctionalMethodOverrides(
                      functionalMethod, declaredTypeDescriptor, sourcePosition);
                }
              }
              default -> {}
            }
          }
        });
  }

  /**
   * Returns true if a JsEnum or a JsEnum array is a parameter or return type of an abstract method
   * of {@code intersectionTypeDescriptor}.
   */
  private static boolean hasJsEnumInAbstractMethods(
      IntersectionTypeDescriptor intersectionTypeDescriptor) {
    return intersectionTypeDescriptor.getIntersectionTypeDescriptors().stream()
        .flatMap(t -> ((DeclaredTypeDescriptor) t).getPolymorphicMethods().stream())
        .filter(MethodDescriptor::isAbstract)
        .flatMap(m ->
            Stream.concat(
                Stream.of(m.getReturnTypeDescriptor()), m.getParameterTypeDescriptors().stream()))
        .anyMatch(t ->
            (t instanceof ArrayTypeDescriptor array ? array.getLeafTypeDescriptor() : t)
                .isJsEnum());
  }

  private void checkJsEnumOverrides(Type type) {
    type.streamMethods()
        .forEach(
            method -> checkJsEnumOverrides(method.getDescriptor(), method.getSourcePosition()));
    for (MethodDescriptor methodDescriptor : type.getTypeDescriptor().getAccidentalOverrides()) {
      checkJsEnumOverrides(methodDescriptor, type.getSourcePosition());
    }
    DeclaredTypeDescriptor typeDescriptor = type.getTypeDescriptor();
    if (typeDescriptor.isFunctionalInterface()) {
      checkFunctionalMethodOverrides(
          typeDescriptor.getFunctionalMethodDescriptor(), typeDescriptor, type.getSourcePosition());
    }
  }

  /**
   * Checks {@code functionalMethod}, the method implemented by a lambda or the single abstract
   * method of a functional interface, against the methods it overrides in {@code typeDescriptor}.
   */
  private void checkFunctionalMethodOverrides(
      MethodDescriptor functionalMethod,
      DeclaredTypeDescriptor typeDescriptor,
      SourcePosition sourcePosition) {
    for (DeclaredTypeDescriptor supertype : typeDescriptor.getAllSuperTypesIncludingSelf()) {
      for (MethodDescriptor method : supertype.getDeclaredMethodDescriptors()) {
        if (method.isPolymorphic()
            && !functionalMethod.isSameMethod(method)
            && functionalMethod.isOverride(method)) {
          checkJsEnumOverride(functionalMethod, method, sourcePosition);
        }
      }
    }
  }

  private void checkJsEnumOverrides(
      MethodDescriptor methodDescriptor, SourcePosition sourcePosition) {
    MethodDescriptor targetMethodDescriptor =
        methodDescriptor.isAccidentalOverride()
            ? methodDescriptor.getBridgeTarget()
            : methodDescriptor;
    for (MethodDescriptor overriddenMethodDescriptor :
        methodDescriptor.getJavaOverriddenMethodDescriptors()) {
      checkJsEnumOverride(targetMethodDescriptor, overriddenMethodDescriptor, sourcePosition);
    }
  }

  private void checkJsEnumOverride(
      MethodDescriptor targetMethodDescriptor,
      MethodDescriptor overriddenMethodDescriptor,
      SourcePosition sourcePosition) {
    MethodDescriptor targetDeclarationDescriptor =
        targetMethodDescriptor.getDeclarationDescriptor();
    MethodDescriptor overriddenDeclarationDescriptor =
        overriddenMethodDescriptor.getDeclarationDescriptor();
    for (int i = 0; i < targetMethodDescriptor.getParameterDescriptors().size(); i++) {
      checkJsEnumOverrideType(
          /* inferredTo= */ targetMethodDescriptor.getParameterTypeDescriptors().get(i),
          /* declaredTo= */ targetDeclarationDescriptor.getParameterTypeDescriptors().get(i),
          /* inferredFrom= */ overriddenMethodDescriptor.getParameterTypeDescriptors().get(i),
          /* declaredFrom= */ overriddenDeclarationDescriptor.getParameterTypeDescriptors().get(i),
          targetMethodDescriptor,
          overriddenDeclarationDescriptor,
          sourcePosition,
          "parameter");
    }

    checkJsEnumOverrideType(
        /* inferredTo= */ overriddenMethodDescriptor.getReturnTypeDescriptor(),
        /* declaredTo= */ overriddenDeclarationDescriptor.getReturnTypeDescriptor(),
        /* inferredFrom= */ targetMethodDescriptor.getReturnTypeDescriptor(),
        /* declaredFrom= */ targetDeclarationDescriptor.getReturnTypeDescriptor(),
        targetMethodDescriptor,
        overriddenDeclarationDescriptor,
        sourcePosition,
        "return type");
  }

  private void checkJsEnumOverrideType(
      TypeDescriptor inferredTo,
      TypeDescriptor declaredTo,
      TypeDescriptor inferredFrom,
      TypeDescriptor declaredFrom,
      MethodDescriptor targetMethodDescriptor,
      MethodDescriptor overriddenDeclarationDescriptor,
      SourcePosition sourcePosition,
      String location) {
    String disallowedType = null;
    if (isDisallowedJsEnumConversion(inferredTo, inferredFrom)) {
      disallowedType = "JsEnum";
    } else if (isDisallowedJsEnumArrayConversion(declaredTo, declaredFrom)
        || isDisallowedJsEnumArrayConversion(inferredTo, inferredFrom)) {
      disallowedType = "JsEnum array";
    } else if (isDisallowedNativeJsArrayConversion(declaredTo, declaredFrom)
        || isDisallowedNativeJsArrayConversion(inferredTo, inferredFrom)) {
      disallowedType = "native JsType array";
    }
    if (disallowedType != null) {
      problems.error(
          sourcePosition,
          "Method '%s' cannot override method '%s' with a %s %s.",
          targetMethodDescriptor.getReadableDescription(),
          overriddenDeclarationDescriptor.getReadableDescription(),
          disallowedType,
          location);
    }
  }

  private void checkJsEnumValueFieldAssignment(Type type) {
    type.accept(
        new AbstractVisitor(NestedTypeTraversal.SKIP) {
          @Override
          public void exitBinaryExpression(BinaryExpression binaryExpression) {
            if (!binaryExpression.getOperator().isSimpleOrCompoundAssignment()) {
              return;
            }
            Expression lhs = binaryExpression.getLeftOperand();
            if (!(lhs instanceof FieldAccess fieldAccess)) {
              return;
            }

            FieldDescriptor fieldDescriptor = fieldAccess.getTarget();
            if (!AstUtils.isJsEnumCustomValueField(fieldDescriptor)) {
              return;
            }

            if (getCurrentMember().isConstructor()
                && getCurrentMember().getDescriptor().getEnclosingTypeDescriptor().isJsEnum()) {
              // JsEnum constructors have more stringent checks elsewhere.
              return;
            }
            SourcePosition sourcePosition = fieldAccess.getSourcePosition();
            problems.error(
                sourcePosition == SourcePosition.NONE ? getSourcePosition() : sourcePosition,
                "Custom-valued JsEnum value field '%s' cannot be assigned.",
                fieldDescriptor.getReadableDescription());
          }
        });
  }

  /** Checks that type references in casts, instanceof and type literals are valid. */
  private void checkTypeLiteralsAndInstanceOfs(Type type) {
    type.accept(
        new AbstractVisitor(NestedTypeTraversal.SKIP) {
          @Override
          public void exitInstanceOfExpression(InstanceOfExpression instanceOfExpression) {
            TypeDescriptor testTypeDescriptor = instanceOfExpression.getTestTypeDescriptor();
            checkInstanceOfOperation(
                testTypeDescriptor, instanceOfExpression, "Cannot do instanceof");
          }

          @Override
          public void exitPattern(Pattern pattern) {
            TypeDescriptor typeDescriptor = pattern.getTypeDescriptor();
            HasSourcePosition hasSourcePosition =
                (HasSourcePosition) getParent(HasSourcePosition.class::isInstance);

            // TODO(b/466506644): Allow unconditional patterns on these types since there is no
            // instanceof check.
            checkInstanceOfOperation(typeDescriptor, hasSourcePosition, "Cannot pattern match");
          }

          private void checkInstanceOfOperation(
              TypeDescriptor typeDescriptor,
              HasSourcePosition hasSourcePosition,
              String messagePrefix) {
            if (typeDescriptor.isNative()
                && typeDescriptor.isInterface()
                && !((DeclaredTypeDescriptor) typeDescriptor).hasCustomIsInstanceMethod()) {
              problems.error(
                  hasSourcePosition.getSourcePosition(),
                  "%s against native JsType interface '%s'.",
                  messagePrefix,
                  typeDescriptor.getReadableDescription());
            } else if (AstUtils.isNonNativeJsEnumArray(typeDescriptor)) {
              problems.error(
                  hasSourcePosition.getSourcePosition(),
                  "%s against JsEnum array '%s'.",
                  messagePrefix,
                  typeDescriptor.getReadableDescription());
            } else if (typeDescriptor.isJsFunctionImplementation()) {
              problems.error(
                  hasSourcePosition.getSourcePosition(),
                  "%s against JsFunction implementation '%s'.",
                  messagePrefix,
                  typeDescriptor.getReadableDescription());
            } else if (typeDescriptor.isJsEnum() && typeDescriptor.isNative()) {
              problems.error(
                  hasSourcePosition.getSourcePosition(),
                  "%s against native JsEnum '%s'.",
                  messagePrefix,
                  typeDescriptor.getReadableDescription());
            } else if (checkWasmRestrictions && typeDescriptor.isNative()) {
              // We currently do a "ref.test extern" in Wasm for instanceof for all native types,
              // which is not useful.
              problems.error(
                  hasSourcePosition.getSourcePosition(),
                  "%s against native JsType '%s'.",
                  messagePrefix,
                  typeDescriptor.getReadableDescription());
            }
          }

          @Override
          public void exitTypeLiteral(TypeLiteral typeLiteral) {
            TypeDescriptor literalTypeDescriptor = typeLiteral.getReferencedTypeDescriptor();
            if (literalTypeDescriptor.isJsEnum() && literalTypeDescriptor.isNative()) {
              problems.error(
                  typeLiteral.getSourcePosition(),
                  "Cannot use native JsEnum literal '%s.class'.",
                  literalTypeDescriptor.getReadableDescription());
            }
          }
        });
  }

  private boolean checkJsType(Type type) {
    TypeDeclaration typeDeclaration = type.getDeclaration();
    if (typeDeclaration.isLocal()) {
      problems.error(
          type.getSourcePosition(),
          "Local class '%s' cannot be a JsType.",
          type.getDeclaration().getReadableDescription());
      return false;
    }

    if (type.getTypeDescriptor().isKotlinCompanionClass()) {
      problems.error(
          type.getSourcePosition(),
          "Companion object '%s' cannot be a JsType.",
          typeDeclaration.getReadableDescription());
      return false;
    }

    if (typeDeclaration.isJavaRecord() && typeDeclaration.isNative()) {
      problems.error(
          type.getSourcePosition(),
          "Record class '%s' cannot be a native JsType.",
          type.getDeclaration().getReadableDescription());
      return false;
    }

    if (typeDeclaration.isNative()) {
      if (!checkNativeJsType(type)) {
        return false;
      }
    }

    return true;
  }

  private void checkAccidentalOverrides(Type type) {
    type.getTypeDescriptor().getAccidentalOverrides().stream()
        .filter(m -> m.getJsInfo().getJsMemberType() != JsMemberType.UNDEFINED_ACCESSOR)
        .forEach(bridge -> checkOverrideConsistency(bridge, type.getSourcePosition()));
  }

  private void checkIllegalOverrides(Method method) {
    Optional<MethodDescriptor> jsOverlayOverride =
        method.getDescriptor().getJavaOverriddenMethodDescriptors().stream()
            .filter(MethodDescriptor::isJsOverlay)
            .findFirst();

    if (jsOverlayOverride.isPresent()) {
      checkState(!jsOverlayOverride.get().isSynthetic());
      problems.error(
          method.getSourcePosition(),
          "Method '%s' cannot override a JsOverlay method '%s'.",
          method.getReadableDescription(),
          jsOverlayOverride.get().getReadableDescription());
    }
  }

  private void checkMember(Member member) {
    MemberDescriptor memberDescriptor = member.getDescriptor();
    if ((!member.isMethod() && !member.isField()) || memberDescriptor.isSynthetic()) {
      return;
    }

    if (!checkJsMemberAnnotations(member)) {
      return;
    }

    if (memberDescriptor.hasAnnotation("jsinterop.annotations.JsIgnore")) {
      if (!checkJsIgnore(member)) {
        return;
      }
    }

    DeclaredTypeDescriptor enclosingTypeDescriptor = memberDescriptor.getEnclosingTypeDescriptor();
    if (enclosingTypeDescriptor.isNative() && enclosingTypeDescriptor.isJsType()) {
      checkMemberOfNativeJsType(member);
    }

    if (enclosingTypeDescriptor.extendsNativeClass()) {
      checkMemberOfSubclassOfNativeClass(member);
    }

    if (memberDescriptor.isJsOverlay()) {
      checkJsOverlay(member);
    }

    if (member.isMethod()) {
      Method method = (Method) member;
      checkIllegalOverrides(method);
      checkMethodParameters(method);
      checkMethodWasmInfo(method);

      if (memberDescriptor.isNative()) {
        checkNativeMethod(method);
      }
      if (memberDescriptor.isJsAsync()) {
        checkJsAsyncMethod(method);
      }
      var methodDescriptor = method.getDescriptor();
      if (methodDescriptor.isSuspendFunction()) {
        if (!checkSuspendFunction(method)) {
          return;
        }
      }
      if (!checkJsPropertyAccessor(method)) {
        return;
      }
      if (methodDescriptor.isRecordComponentAccessor()) {
        checkRecordComponentAccessor(method);
      }
      if (methodDescriptor.getEnclosingTypeDescriptor().isInterface()) {
        checkInterfaceMethod(method);
      }
      if (methodDescriptor.isCustomIsInstanceMethod()) {
        checkCustomIsInstanceMethod(method);
      }
    }

    if (memberDescriptor.canBeReferencedExternally()) {
      checkUnusableByJs(member);
    }

    if (!checkQualifiedJsName(member)) {
      return;
    }

    checkOverrideConsistency(member);
  }

  private void checkMemberOfSubclassOfNativeClass(Member member) {
    if (member.isStatic() || member.isConstructor() || member.getDescriptor().isJsOverlay()) {
      return;
    }

    member.accept(
        // `super` in nested types refers to their own supertypes, and their members are checked on
        // their own.
        new AbstractVisitor(NestedTypeTraversal.SKIP) {
          @Override
          public void exitMethodCall(MethodCall methodCall) {
            if (!(methodCall.getQualifier() instanceof SuperReference)) {
              return;
            }
            MethodDescriptor target = methodCall.getTarget();
            if (target.isOrOverridesJavaLangObjectMethod()) {
              problems.error(
                  methodCall.getSourcePosition(),
                  "Cannot use 'super' to call '%s' from a subclass of a native class.",
                  target.getReadableDescription());
            }
          }
        });
  }

  private void checkNativeMethod(Method method) {
    MethodDescriptor methodDescriptor = method.getDescriptor();

    if (checkWasmRestrictions) {
      // Members of native types are checked elsewhere.
      checkWasmNativeMethodSignature(method);

      if (AstUtils.isWasmNativeJsMember(methodDescriptor)) {
        // We don't support native.js methods to be non-JS member in J2Wasm. The name would be
        // undefined.
        checkNativeMethodUnusableByJs(method);
      }
      return;
    }

    if (isUnusableByJsSuppressed(methodDescriptor)) {
      return;
    }

    checkNativeMethodUnusableByJs(method);
  }

  private void checkNativeMethodUnusableByJs(Method method) {
    MethodDescriptor methodDescriptor = method.getDescriptor();
    checkState(methodDescriptor.isNative());
    if (!methodDescriptor.isConstructor() && !methodDescriptor.isJsMember()) {
      problems.error(
          method.getSourcePosition(),
          "[unusable-by-js] Native '%s' is exposed to JavaScript without @JsMethod.",
          method.getReadableDescription());
    }
  }

  private void checkInterfaceMethod(Method method) {
    MethodDescriptor methodDescriptor = method.getDescriptor();
    if (!methodDescriptor.getEnclosingTypeDescriptor().isNative()
        && methodDescriptor.getVisibility().isPrivate()
        && methodDescriptor.isInstanceMember()) {
      checkNotJsMember(method, "Interface private");
    }
  }

  private void checkJsAsyncMethod(Method method) {
    if (checkWasmRestrictions) {
      problems.error(
          method.getSourcePosition(),
          "JsAsync method '%s' is not supported in Wasm.",
          method.getReadableDescription());
      return;
    }
    TypeDescriptor returnType = method.getDescriptor().getReturnTypeDescriptor();
    if (returnType instanceof DeclaredTypeDescriptor returnTypeDescriptor) {
      String qualifiedJsName = returnTypeDescriptor.getQualifiedJsName();
      if (qualifiedJsName.equals("IThenable") || qualifiedJsName.equals("Promise")) {
        return;
      }
    }
    problems.error(
        method.getSourcePosition(),
        "JsAsync method '%s' should return either 'IThenable' or 'Promise' but returns '%s'.",
        method.getReadableDescription(),
        returnType.getReadableDescription());
  }

  private boolean checkSuspendFunction(Method method) {
    if (method.getDescriptor().getJsInfo().getJsMemberType() != JsMemberType.NONE) {
      problems.error(
          method.getSourcePosition(),
          "Suspend function '%s' cannot have JsInterop annotations.",
          method.getReadableDescription());
      return false;
    }
    return true;
  }

  private void checkRecordComponentAccessor(Method method) {
    if (method.getDescriptor().getEnclosingTypeDescriptor().getTypeDeclaration().getSourceLanguage()
        == SourceLanguage.KOTLIN) {
      // Accessors in Kotlin data classes with @JvmRecord - although looks like component accessors,
      // still follow Kotlin annotation targeting. Java targeting rules and related validations are
      // irrelevant.
      return;
    }
    if (method.getDescriptor().getOriginalJsInfo().getHasJsMemberAnnotation()) {
      if (method.getDescriptor().getOriginalJsInfo().getJsMemberType() == JsMemberType.METHOD) {
        // Explicitly reject JsMethod since it is disallowed regardless of the annotation
        // location. To catch the issue, we are allowing compiler to read the annotation from
        // generated accessors but as a result we cannot tell if the annotation was on the
        // accessor or the component. So the message could be slightly off when it is explicitly
        // set on the accessor as we refer to it as "component".
        problems.error(
            method.getSourcePosition(),
            "Record component '%s' cannot be a JsMethod.",
            method.getDescriptor().getReadableDescription());
      } else {
        problems.error(
            method.getSourcePosition(),
            "Record component accessor '%s' should declare its JsInterop annotations on the"
                + " component.",
            method.getDescriptor().getReadableDescription());
      }
    }
  }

  private void checkCustomIsInstanceMethod(Method method) {
    MethodDescriptor methodDescriptor = method.getDescriptor();
    if (methodDescriptor.isInstanceMember() && !isJvmStaticCompanionMethod(methodDescriptor)) {
      problems.error(
          method.getSourcePosition(),
          "Custom '$isInstance' method '%s' has to be static.",
          method.getReadableDescription());
    }
    if (methodDescriptor.getVisibility().isPrivate()) {
      problems.error(
          method.getSourcePosition(),
          "Custom '$isInstance' method '%s' has to be non private.",
          method.getReadableDescription());
    }
    if (!TypeDescriptors.isPrimitiveBoolean(methodDescriptor.getReturnTypeDescriptor())) {
      problems.error(
          method.getSourcePosition(),
          "Custom '$isInstance' method '%s' has to return 'boolean'.",
          method.getReadableDescription());
    }
    if (methodDescriptor.isNative()) {
      problems.error(
          method.getSourcePosition(),
          "Custom '$isInstance' method '%s' cannot be native.",
          method.getReadableDescription());
    }
    if (!checkWasmRestrictions) {
      return;
    }
    DeclaredTypeDescriptor enclosingTypeDescriptor = methodDescriptor.getEnclosingTypeDescriptor();
    if (!enclosingTypeDescriptor.isNative()) {
      // In Wasm, custom $isInstance methods are only supported in native types.
      // TODO(b/586532636): Remove the exception for the JRE.
      if (!enclosingTypeDescriptor.getTypeDeclaration().getPackageName().startsWith("java.")) {
        problems.error(
            method.getSourcePosition(),
            "Custom '$isInstance' method '%s' is only supported in native JsTypes.",
            method.getReadableDescription());
      }
      return;
    }
    TypeDescriptor parameterTypeDescriptor =
        Iterables.getOnlyElement(methodDescriptor.getParameterTypeDescriptors());
    if (!(parameterTypeDescriptor instanceof DeclaredTypeDescriptor)
        || !parameterTypeDescriptor.isNative()) {
      problems.error(
          method.getSourcePosition(),
          "Custom '$isInstance' method '%s' has to take a parameter of a native JsType.",
          method.getReadableDescription());
    }
  }

  private static boolean isJvmStaticCompanionMethod(MethodDescriptor methodDescriptor) {
    DeclaredTypeDescriptor enclosingType = methodDescriptor.getEnclosingTypeDescriptor();
    if (!enclosingType.isKotlinCompanionClass()) {
      return false;
    }
    DeclaredTypeDescriptor companionEnclosingType = enclosingType.getEnclosingTypeDescriptor();
    return companionEnclosingType != null
        && companionEnclosingType.getDeclaredMethodDescriptors().stream()
            .anyMatch(m -> m.isStatic() && m.isSameSignature(methodDescriptor));
  }

  private void checkOverrideConsistency(Member member) {
    if (!member.isMethod()) {
      return;
    }
    Method method = (Method) member;
    checkOverrideConsistency(method.getDescriptor(), method.getSourcePosition());
  }

  private void checkOverrideConsistency(
      MethodDescriptor methodDescriptor, SourcePosition sourcePosition) {
    if (!methodDescriptor.isJsMember()) {
      return;
    }

    // Accidental overrides are represented as a synthetic method whose target is the implementing
    // method. If the target is not itself a js member, then use the accidental override descriptor
    // for the consistency check (to catch inconsistencies between interfaces).
    MethodDescriptor targetMethodDescriptor =
        methodDescriptor.isAccidentalOverride() && methodDescriptor.getBridgeTarget().isJsMember()
            ? methodDescriptor.getBridgeTarget()
            : methodDescriptor;

    for (MethodDescriptor overriddenMethodDescriptor :
        methodDescriptor.getJavaOverriddenMethodDescriptors()) {
      if (!overriddenMethodDescriptor.isJsMember() || overriddenMethodDescriptor.isBridge()) {
        continue;
      }

      if (!targetMethodDescriptor.canInheritsJsInfoFrom(overriddenMethodDescriptor)) {
        // Only methods that have the same jsinfo compatibility signature have to agree in the
        // name. An override that specializes the parameters needs to have a different name than
        // the method it overrides.
        continue;
      }

      if (overriddenMethodDescriptor.isJsMethod() != targetMethodDescriptor.isJsMethod()) {
        // Overrides can not change JsMethod to JsProperty nor vice versa.
        problems.error(
            sourcePosition,
            "%s '%s'%s cannot override %s '%s'.",
            targetMethodDescriptor.isJsMethod() ? "JsMethod" : "JsProperty",
            targetMethodDescriptor.getReadableDescription(),
            getAccidentalOverrideMessage(methodDescriptor, MethodDescriptor::isJsMethod),
            overriddenMethodDescriptor.isJsMethod() ? "JsMethod" : "JsProperty",
            overriddenMethodDescriptor.getReadableDescription());
        break;
      }

      String parentName = overriddenMethodDescriptor.getSimpleJsName();
      if (!parentName.equals(targetMethodDescriptor.getSimpleJsName())) {
        problems.error(
            sourcePosition,
            "'%s' cannot be assigned JavaScript name '%s'%s that is different from the"
                + " JavaScript name of a method it overrides ('%s' with JavaScript name '%s').",
            targetMethodDescriptor.getReadableDescription(),
            targetMethodDescriptor.getSimpleJsName(),
            getAccidentalOverrideMessage(methodDescriptor, MethodDescriptor::getSimpleJsName),
            overriddenMethodDescriptor.getReadableDescription(),
            parentName);
        break;
      }

      if (overriddenMethodDescriptor.isJsMethod()
          && overriddenMethodDescriptor.isVarargs() != targetMethodDescriptor.isVarargs()) {
        // JS callers pass the arguments according to the contract of the overridden method, so
        // overrides can not change an array parameter into varargs nor vice versa.
        problems.error(
            sourcePosition,
            "JsMethod '%s'%s cannot override JsMethod '%s' with a different varargs signature.",
            targetMethodDescriptor.getReadableDescription(),
            getAccidentalOverrideMessage(methodDescriptor, MethodDescriptor::isVarargs),
            overriddenMethodDescriptor.getReadableDescription());
        break;
      }
    }
  }

  /**
   * Gets a description of where the given accidental override is from, or empty string if it's not
   * an accidental override.
   */
  private static <T> String getAccidentalOverrideMessage(
      MethodDescriptor methodDescriptor, Function<MethodDescriptor, T> matchOverrideBy) {
    if (!methodDescriptor.isAccidentalOverride()) {
      // Not an accidental override.
      return "";
    }

    // Two cases here:
    if (methodDescriptor.getBridgeTarget().isJsMember()) {
      // 1. The bridge target is a js member: the conflict is between the parent method
      // (the bridge target) and an interface method that was overridden by it.
      // Simply report the enclosing type.
      return String.format(
          " (exposed by %s)",
          methodDescriptor.getEnclosingTypeDescriptor().getQualifiedSourceName());
    }

    // 2. The bridge target is not a js member; the conflict is between two interface methods.
    // Report a best-effort description of the conflict by finding the interface that the
    // bridge got its js info from; this is the one that conflicts with the other interface
    // method.
    return methodDescriptor.getJavaOverriddenMethodDescriptors().stream()
        .filter(m -> matchOverrideBy.apply(m).equals(matchOverrideBy.apply(methodDescriptor)))
        .findFirst()
        .map(m ->
            String.format(
                " (inherited from %s)", m.getEnclosingTypeDescriptor().getQualifiedSourceName()))
        // The condition to enter this method ensures that we should always have a value here.
        .get();
  }

  private boolean checkNestedNativeType(Type type) {
    TypeDeclaration typeDeclaration = type.getDeclaration();
    TypeDeclaration enclosingTypeDeclaration = typeDeclaration.getEnclosingTypeDeclaration();
    if (typeDeclaration.hasCustomizedJsNamespace()
        || enclosingTypeDeclaration == null
        || !JsUtils.isSpecialJsType(enclosingTypeDeclaration.getQualifiedJsName())) {
      return true;
    }

    problems.error(
        type.getSourcePosition(),
        "Native JsType '%s' cannot be nested under namespace '%s'.",
        typeDeclaration.getReadableDescription(),
        enclosingTypeDeclaration.getQualifiedJsName());
    return false;
  }

  private void checkQualifiedJsName(Type type) {
    if (type.getDeclaration().isStarOrUnknown()) {
      // WasmExtern has static native methods so declared as a class but sill safe since we control
      // the definition and things like instanceof is already forbidden in Wasm.
      if (TypeDescriptors.get().javaemulInternalWasmExtern != type.getTypeDescriptor()
          && (!type.isNative()
              || !type.isInterface()
              || !JsUtils.isGlobal(type.getJsNamespace()))) {
        problems.error(
            type.getSourcePosition(),
            "Only native interfaces in the global namespace can be named '%s'.",
            type.getSimpleJsName());
      }
      return;
    }

    checkJsName(type);

    String namespace = type.getJsNamespace();
    // Permit empty namespaces on native JsTypes to represent a top-level non-extern type. This
    // works since the first component of the name is always used as the last component of the
    // import statement.
    boolean isValidEmptyNamespace = namespace.isEmpty() && type.getDeclaration().isNative();

    if (!isValidEmptyNamespace) {
      checkJsNamespace(type);
    }
  }

  private boolean checkQualifiedJsName(Member member) {
    if (member.isConstructor()) {
      // Constructors always inherit their name and namespace from the enclosing type.
      // The corresponding checks are done for the type separately.
      return true;
    }

    if (!isValidUnnamedJsMember(member) && !checkJsName(member)) {
      return false;
    }

    if (member.getJsNamespace() == null) {
      return true;
    }

    if (member
        .getJsNamespace()
        .equals(member.getDescriptor().getEnclosingTypeDescriptor().getQualifiedJsName())) {
      // Namespace set by the enclosing type has already been checked.
      return true;
    }

    if (!member.isStatic()) {
      problems.error(
          member.getSourcePosition(),
          "Instance member '%s' cannot declare a namespace.",
          member.getReadableDescription());
      return false;
    }

    if (!member.isNative()) {
      problems.error(
          member.getSourcePosition(),
          "Non-native member '%s' cannot declare a namespace.",
          member.getReadableDescription());
      return false;
    }

    return checkJsNamespace(member);
  }

  /**
   * Checks if the given member is properly using an empty JS name.
   *
   * <p>A valid use-case for this is for when you need to refer to a JS property/function that is
   * itself a namespace.
   */
  private static boolean isValidUnnamedJsMember(Member member) {
    String jsName = member.getSimpleJsName();
    if (jsName == null || !jsName.isEmpty() || !member.isStatic()) {
      return false;
    }
    // If you're unnamed then you must have an explicit namespace.
    if (member.getDescriptor().getJsInfo().getJsNamespace() == null) {
      return false;
    }
    return member.isMethod() && member.isNative();
  }

  private static final ImmutableSet<String> JS_MEMBER_ANNOTATIONS =
      ImmutableSet.of(
          "jsinterop.annotations.JsConstructor",
          "jsinterop.annotations.JsMethod",
          "jsinterop.annotations.JsProperty",
          "jsinterop.annotations.JsIgnore",
          "jsinterop.annotations.JsOverlay");

  private boolean checkJsMemberAnnotations(Member member) {
    ImmutableList<DeclaredTypeDescriptor> annotations =
        member.getDescriptor().getAnnotations().stream()
            .map(Annotation::getTypeDescriptor)
            .filter(t -> JS_MEMBER_ANNOTATIONS.contains(t.getQualifiedSourceName()))
            .limit(2)
            .collect(toImmutableList());

    if (annotations.size() == 2) {
      problems.error(
          member.getSourcePosition(),
          "Member '%s' cannot have both @%s and @%s at the same time.",
          member.getReadableDescription(),
          annotations.get(0).getSimpleSourceName(),
          annotations.get(1).getSimpleSourceName());
      return false;
    }

    return true;
  }

  private void checkJsOverlay(Member member) {
    if (member.getDescriptor().isSynthetic()) {
      return;
    }

    MemberDescriptor memberDescriptor = member.getDescriptor();
    String readableDescription = memberDescriptor.getReadableDescription();
    if (!memberDescriptor.getEnclosingTypeDescriptor().isNative()
        && !memberDescriptor.getEnclosingTypeDescriptor().isJsFunctionInterface()) {
      problems.error(
          member.getSourcePosition(),
          "JsOverlay '%s' can only be declared in a native type or @JsFunction interface.",
          readableDescription);
      return;
    }

    if (member.isMethod()) {
      if (!isEffectivelyFinal(memberDescriptor)
          && !memberDescriptor.isStatic()
          && !memberDescriptor.isDefaultMethod()) {
        problems.error(
            member.getSourcePosition(),
            "JsOverlay method '%s' has to be final.",
            readableDescription);
        return;
      }
    }

    if (member.isField() && !memberDescriptor.isStatic()) {
      problems.error(
          member.getSourcePosition(),
          "JsOverlay field '%s' can only be static.",
          readableDescription);
    }

    checkImplementableStatically(member, "JsOverlay");
  }

  private boolean checkJsIgnore(Member member) {
    MemberDescriptor memberDescriptor = member.getDescriptor();
    DeclaredTypeDescriptor enclosingTypeDescriptor = memberDescriptor.getEnclosingTypeDescriptor();
    if (!enclosingTypeDescriptor.isJsType()
        // AutoValue copies member annotations but not type annotations to the generated
        // implementation class, resulting in @JsIgnore on a non-@JsType class.
        && !AstUtils.isAutoValueGenerated(enclosingTypeDescriptor.getTypeDeclaration())) {
      cannotHaveJsIgnore(member, "Non-JsType");
      return false;
    }

    if (enclosingTypeDescriptor.isNative()) {
      cannotHaveJsIgnore(member, "Native JsType");
      return false;
    }

    // Record components are part of the record's public API and can have @JsIgnore, but their
    // backing fields are private.
    if (!memberDescriptor.getVisibility().isPublic()
        && !(memberDescriptor instanceof FieldDescriptor field && field.isRecordComponentField())) {
      cannotHaveJsIgnore(member, "Non-public");
      return false;
    }

    return true;
  }

  private void cannotHaveJsIgnore(Member member, String reason) {
    problems.error(
        member.getSourcePosition(),
        "%s member '%s' cannot have @JsIgnore.",
        reason,
        member.getDescriptor().getReadableDescription());
  }

  // Do not move this one to MemberDescriptor since getMemberTypeDeclarations is not correct for
  // enums with subtypes from the dependencies.
  boolean isEffectivelyFinal(MemberDescriptor memberDescriptor) {
    TypeDeclaration enclosingTypeDeclaration =
        memberDescriptor.getEnclosingTypeDescriptor().getTypeDeclaration();
    return memberDescriptor.isFinal()
        || memberDescriptor.getVisibility().isPrivate()
        || enclosingTypeDeclaration.isFinal();
  }

  private boolean checkNativeJsType(Type type) {
    TypeDeclaration typeDeclaration = type.getDeclaration();
    String readableDescription = typeDeclaration.getReadableDescription();

    if (type.isEnumOrSubclass()) {
      problems.error(
          type.getSourcePosition(),
          "Enum '%s' cannot be a native JsType. Use '@JsEnum(isNative = true)' instead.",
          readableDescription);
      return false;
    }
    if (typeDeclaration.isCapturingEnclosingInstance()) {
      problems.error(
          type.getSourcePosition(),
          "Non static inner class '%s' cannot be a native JsType.",
          readableDescription);
      return false;
    }

    if (typeDeclaration.isSealed()) {
      problems.error(
          type.getSourcePosition(),
          "Sealed %s '%s' cannot be a native JsType.",
          typeDeclaration.isInterface() ? "interface" : "class",
          readableDescription);
    }

    type.getSuperTypesStream()
        .filter(typeDescriptor -> typeDescriptor.getTypeDeclaration().isSealed())
        .forEach(superType ->
            problems.error(
                type.getSourcePosition(),
                "Native JsType '%s' cannot %s sealed %s '%s'.",
                readableDescription,
                type.isInterface() || superType.isClass() ? "extend" : "implement",
                superType.isInterface() ? "interface" : "class",
                superType.getReadableDescription()));

    type.getSuperTypesStream()
        .filter(Predicates.not(TypeDescriptors::isJavaLangObject))
        .filter(Predicates.not(TypeDescriptor::isNative))
        .findFirst()
        .ifPresent(t ->
            problems.error(
                type.getSourcePosition(),
                "Native JsType '%s' can only %s native JsType %s.",
                readableDescription,
                type.isInterface() || t.isClass() ? "extend" : "implement",
                t.isClass() ? "classes" : "interfaces"));

    if (type.hasInstanceInitializerBlocks()) {
      problems.error(
          type.getSourcePosition(),
          "Native JsType '%s' cannot have an instance initializer.",
          type.getDeclaration().getReadableDescription());
    }
    return true;
  }

  private void checkMemberOfNativeJsType(Member member) {
    MemberDescriptor memberDescriptor = member.getDescriptor();
    if (memberDescriptor.isJsOverlay() || memberDescriptor.isSynthetic()) {
      return;
    }

    String readableDescription = member.getReadableDescription();
    JsMemberType jsMemberType = memberDescriptor.getJsInfo().getJsMemberType();
    switch (jsMemberType) {
      case CONSTRUCTOR -> {
        if (!((Method) member).isEmpty()) {
          problems.error(
              member.getSourcePosition(),
              "Native JsType constructor '%s' cannot have non-empty method body.",
              readableDescription);
          return;
        }
      }
      case METHOD, GETTER, SETTER -> {
        if (!member.isAbstract() && !member.isNative()) {
          problems.error(
              member.getSourcePosition(),
              "Native JsType method '%s' should be native, abstract or JsOverlay.",
              readableDescription);
          return;
        }
      }
      case PROPERTY -> {
        Field field = (Field) member;
        if (field.hasInitializer()) {
          problems.error(
              field.getSourcePosition(),
              "Native JsType field '%s' cannot have initializer.",
              readableDescription);
          return;
        }
      }
      case NONE, UNDEFINED_ACCESSOR -> {
        // Nothing to check here. An error will be emitted for NONE and UNDEFINED_ACCESSOR
        // elsewhere.
        return;
      }
    }

    if (!checkWasmRestrictions) {
      return;
    }

    // At this point all JsMember methods reach here and those are all implemented by the native
    // type.
    checkState(memberDescriptor.isJsMember());

    // Check Wasm restrictions on native JsMember methods and fields.
    if (member.isMethod()) {
      checkWasmNativeMethodSignature((Method) member);
    } else {
      Field field = (Field) member;
      if (!canCrossWasmJavaScriptBoundary(field.getDescriptor().getTypeDescriptor())) {
        problems.error(
            field.getSourcePosition(),
            "Native JsType field '%s' cannot be of type '%s'.",
            readableDescription,
            field.getDescriptor().getTypeDescriptor().getReadableDescription());
      }
    }
  }

  private void checkJsFunction(Type type) {
    String readableDescription = type.getDeclaration().getReadableDescription();
    if (!type.getDeclaration().isFunctionalInterface()) {
      problems.error(
          type.getSourcePosition(),
          "JsFunction '%s' has to be a functional interface.",
          readableDescription);
      return;
    }

    if (!type.getSuperInterfaceTypeDescriptors().isEmpty()) {
      problems.error(
          type.getSourcePosition(),
          "JsFunction '%s' cannot extend other interfaces.",
          readableDescription);
    }

    if (type.getDeclaration().isJsType()) {
      problems.error(
          type.getSourcePosition(),
          "'%s' cannot be both a JsFunction and a JsType at the same time.",
          readableDescription);
    }

    for (Member member : type.getMembers()) {
      checkMemberOfJsFunction(type, member);
    }
  }

  private void checkMemberOfJsFunction(Type type, Member member) {
    MemberDescriptor memberDescriptor = member.getDescriptor();
    String messagePrefix = "JsFunction interface";

    if (memberDescriptor.isSynthetic()) {
      return;
    }

    if (!checkNotJsMember(member, messagePrefix)) {
      return;
    }

    if (member.isMethod()) {
      Method method = (Method) member;
      if (method.getDescriptor().isOrOverridesJsFunction()) {
        checkJsFunctionMethodSignature(type, method);
        return;
      }
    }

    checkMustBeJsOverlay(member, messagePrefix);
  }

  private void checkMethodWasmInfo(Method method) {
    MethodDescriptor methodDescriptor = method.getDescriptor();
    if (AstUtils.isAnnotatedWithWasm(method.getDescriptor())
        && !(method.isNative() && method.isStatic())) {
      problems.warning(
          method.getSourcePosition(),
          "Wasm method '%s' needs to be static native",
          methodDescriptor.getReadableDescription());
    }
  }

  private void checkWasmNativeMethodSignature(Method method) {
    if (AstUtils.isAnnotatedWithWasm(method.getDescriptor())
        // TODO(b/540393685): Native methods and exported methods should be handled similarly.
        || isUnusableByJsSuppressed(method.getDescriptor())) {
      return;
    }

    checkMethodSignature(method, this::canCrossWasmJavaScriptBoundary);
  }

  /**
   * Checks whether the specified type can be imported from JavaScript or exported to JavaScript
   * from Wasm.
   */
  private boolean canCrossWasmJavaScriptBoundary(TypeDescriptor typeDescriptor) {
    typeDescriptor = typeDescriptor.toRawTypeDescriptor();
    return typeDescriptor.isPrimitive()
        || TypeDescriptors.isJavaLangObject(typeDescriptor)
        || TypeDescriptors.isJavaLangString(typeDescriptor)
        || TypeDescriptors.isBoxedBooleanOrDoubleOrLong(typeDescriptor)
        || TypeDescriptors.isSupertypeOfBoxedTypeAsJsPrimitives(typeDescriptor)
        || typeDescriptor.isNative()
        || typeDescriptor.isJsFunctionInterface()
        // Have to allow funcrefs through, because it is part of the JRE. This is safe because users
        // cannot use it.
        || TypeDescriptors.isWasmFuncref(typeDescriptor)
        || (checkWasmCustomDescriptorsJsInterop && isWasmJsExportedType(typeDescriptor));
  }

  private void checkMethodSignature(MethodLike methodLike, Predicate<TypeDescriptor> checkType) {
    Variable jsVarargsParameter = methodLike.getJsVarargsParameter();
    for (Variable parameter : methodLike.getParameters()) {
      TypeDescriptor parameterTypeDescriptor = parameter.getTypeDescriptor();
      // JS varargs are passed as individual arguments, so it is the component type of the array
      // that needs to be checked.
      TypeDescriptor checkedTypeDescriptor =
          parameter == jsVarargsParameter
              ? ((ArrayTypeDescriptor) parameterTypeDescriptor).getComponentTypeDescriptor()
              : parameterTypeDescriptor;
      SourcePosition sourcePosition = parameter.getSourcePosition();
      if (!checkType.test(checkedTypeDescriptor)) {
        problems.error(
            sourcePosition == SourcePosition.NONE ? methodLike.getSourcePosition() : sourcePosition,
            "Parameter '%s' in '%s' cannot be of type '%s'.",
            parameter.getName(),
            methodLike.getReadableDescription(),
            parameterTypeDescriptor.getReadableDescription());
      }
    }

    TypeDescriptor returnTypeDescriptor = methodLike.getDescriptor().getReturnTypeDescriptor();
    if (!checkType.test(returnTypeDescriptor)) {
      problems.error(
          methodLike.getSourcePosition(),
          "Return type of '%s' cannot be of type '%s'.",
          methodLike.getReadableDescription(),
          returnTypeDescriptor.getReadableDescription());
    }
  }

  private void checkJsFunctionMethodSignature(Type type, Method method) {
    Set<TypeDeclaration> foundJsFunctions = new LinkedHashSet<>();

    Queue<MethodDescriptor> unexploredJsFunctionMethods = new ArrayDeque<>();
    MethodDescriptor jsFunctionMethodDescriptor = method.getDescriptor();

    if (!jsFunctionMethodDescriptor.getTypeParameterTypeDescriptors().isEmpty()) {
      problems.error(
          method.getSourcePosition(),
          "JsFunction '%s' cannot declare type parameters. Type parameters must "
              + "be declared on the enclosing interface instead.",
          method.getReadableDescription());
      return;
    }
    unexploredJsFunctionMethods.offer(jsFunctionMethodDescriptor);

    MethodDescriptor jsFunctionMethod;
    while ((jsFunctionMethod = unexploredJsFunctionMethods.poll()) != null) {

      Set<TypeDescriptor> referencedTypes = new LinkedHashSet<>();
      // Find references to JsFunctions in the parameters,
      jsFunctionMethod
          .getParameterTypeDescriptors()
          .forEach(t -> addReferencedTypes(t, referencedTypes));
      // and in the return type,
      addReferencedTypes(jsFunctionMethod.getReturnTypeDescriptor(), referencedTypes);

      // only explore further the newly found jsfunctions.
      referencedTypes.forEach(t -> {
        if (!t.isJsFunctionInterface()) {
          return;
        }
        DeclaredTypeDescriptor jsFunctionType = (DeclaredTypeDescriptor) t;
        if (foundJsFunctions.add(jsFunctionType.getTypeDeclaration())) {
          unexploredJsFunctionMethods.offer(
              jsFunctionType.getDeclarationDescriptor().getJsFunctionMethodDescriptor());
        }
      });

      if (foundJsFunctions.contains(type.getDeclaration())) {
        problems.error(
            method.getSourcePosition(),
            "JsFunction '%s' cannot refer recursively to itself%s. (b/153591461)",
            method.getReadableDescription(),
            jsFunctionMethod.getEnclosingTypeDescriptor() == type.getTypeDescriptor()
                ? ""
                : " (via " + jsFunctionMethod.getReadableDescription() + ")");
        return;
      }
    }
  }

  // Collects all references to JsFunctions that appear in the type signature.
  private static void addReferencedTypes(
      TypeDescriptor typeDescriptor, Set<TypeDescriptor> referencedTypes) {
    if (!referencedTypes.add(typeDescriptor)) {
      return;
    }
    switch (typeDescriptor) {
      case DeclaredTypeDescriptor declaredTypeDescriptor ->
          declaredTypeDescriptor
              .getTypeArgumentDescriptors()
              .forEach(t -> addReferencedTypes(t, referencedTypes));

      case ArrayTypeDescriptor arrayTypeDescriptor ->
          addReferencedTypes(arrayTypeDescriptor.getLeafTypeDescriptor(), referencedTypes);

      case IntersectionTypeDescriptor intersectionTypeDescriptor ->
          intersectionTypeDescriptor
              .getIntersectionTypeDescriptors()
              .forEach(t -> addReferencedTypes(t, referencedTypes));

      case TypeVariable typeVariable ->
          addReferencedTypes(typeVariable.getUpperBoundTypeDescriptor(), referencedTypes);

      default -> checkState(typeDescriptor.isPrimitive());
    }
  }

  private void checkMustBeJsOverlay(Member member, String messagePrefix) {
    MemberDescriptor memberDescriptor = member.getDescriptor();
    if (memberDescriptor.isJsOverlay()) {
      return;
    }

    problems.error(
        member.getSourcePosition(),
        "%s '%s' cannot declare non-JsOverlay member '%s'.",
        messagePrefix,
        memberDescriptor.getEnclosingTypeDescriptor().getTypeDeclaration().getReadableDescription(),
        member.getReadableDescription());
  }

  private void checkJsFunctionImplementation(Type type) {
    TypeDeclaration typeDeclaration = type.getDeclaration();
    String readableDescription = typeDeclaration.getReadableDescription();
    if (!typeDeclaration.isFinal() && !typeDeclaration.isAnonymous()) {
      problems.error(
          type.getSourcePosition(),
          "JsFunction implementation '%s' must be final.",
          readableDescription);
    }

    if (typeDeclaration.isJsType()) {
      problems.error(
          type.getSourcePosition(),
          "'%s' cannot be both a JsFunction implementation and a JsType at the same time.",
          readableDescription);
    }

    if (type.getSuperInterfaceTypeDescriptors().size() != 1) {
      problems.error(
          type.getSourcePosition(),
          "JsFunction implementation '%s' cannot implement more than one interface.",
          readableDescription);
      return;
    }

    if (!TypeDescriptors.isJavaLangObject(type.getSuperTypeDescriptor())) {
      problems.error(
          type.getSourcePosition(),
          "JsFunction implementation '%s' cannot extend a class.",
          readableDescription);
      return;
    }

    for (Member member : type.getMembers()) {
      checkMemberOfJsFunctionImplementation(type, member);
    }
  }

  private void checkMemberOfJsFunctionImplementation(Type type, Member member) {
    MemberDescriptor memberDescriptor = member.getDescriptor();
    if (memberDescriptor.isSynthetic()) {
      return;
    }

    checkImplementableStatically(member, "JsFunction implementation");

    if (member.isMethod()) {
      Method method = (Method) member;
      if (method.getDescriptor().isOrOverridesJsFunction()) {
        checkJsFunctionMethodSignature(type, method);
      }
    }
  }

  private void checkImplementableStatically(Member member, String messagePrefix) {
    MemberDescriptor memberDescriptor = member.getDescriptor();

    if (member.isMethod()) {
      Method method = (Method) member;
      boolean hasNonJsFunctionOverride =
          method.getDescriptor().getJavaOverriddenMethodDescriptors().stream()
              .anyMatch(Predicates.not(MethodDescriptor::isJsFunction));

      if (hasNonJsFunctionOverride) {
        // Methods that are not effectively static dispatch are disallowed.
        problems.error(
            member.getSourcePosition(),
            "%s method '%s' cannot override a supertype method.",
            messagePrefix,
            memberDescriptor.getReadableDescription());
        return;
      }

      if (method.isNative()) {
        // Only perform this check for methods to avoid giving error on fields that are not
        // explicitly marked native.
        problems.error(
            method.getSourcePosition(),
            "%s method '%s' cannot be native.",
            messagePrefix,
            method.getReadableDescription());
        return;
      }

      DeclaredTypeDescriptor enclosingTypeDescriptor =
          method.getDescriptor().getEnclosingTypeDescriptor();
      method.accept(
          // Visits nested types since they can refer to the supertypes of the enclosing type, e.g.
          // `Outer.super.m()`.
          new AbstractVisitor(NestedTypeTraversal.VISIT) {
            @Override
            public void exitSuperReference(SuperReference superReference) {
              // Only report super references that refer to the enclosing type, i.e. not the ones
              // that appear in local or anonymous classes and refer to their own supertypes.
              if (superReference.getTypeDescriptor().isSameBaseType(enclosingTypeDescriptor)) {
                reportError();
              }
            }

            @Override
            public void exitMethodCall(MethodCall methodCall) {
              // Super method references and qualified super calls (e.g. `super::m` and
              // `Outer.super.m()`) are normalized to statically dispatched calls qualified by a
              // ThisReference.
              if (methodCall.isStaticDispatch()
                  && methodCall.getQualifier() instanceof ThisOrSuperReference qualifier
                  && qualifier.getTypeDescriptor().isSameBaseType(enclosingTypeDescriptor)) {
                reportError();
              }
            }

            private void reportError() {
              problems.error(
                  getSourcePosition(),
                  "Cannot use 'super' in %s method '%s'.",
                  messagePrefix,
                  method.getReadableDescription());
            }
          });
    }

    checkNotJsMember(member, messagePrefix);
  }

  private boolean checkNotJsMember(Member member, String messagePrefix) {
    if (!member.isInitializerBlock() && member.getDescriptor().isJsMember()) {
      problems.error(
          member.getSourcePosition(),
          "%s member '%s' cannot be JsMethod nor JsProperty nor JsConstructor.",
          messagePrefix,
          member.getReadableDescription());
      return false;
    }
    return true;
  }

  private void checkJsFunctionSubtype(Type type) {
    type.getSuperTypesStream()
        .filter(DeclaredTypeDescriptor::isJsFunctionInterface)
        .findFirst()
        .ifPresent(superInterface ->
            problems.error(
                type.getSourcePosition(),
                "'%s' cannot extend JsFunction '%s'.",
                type.getDeclaration().getReadableDescription(),
                superInterface.getReadableDescription()));
  }

  private <T extends HasJsNameInfo & HasSourcePosition & HasReadableDescription>
      boolean checkJsName(T item) {
    String jsName = item.getSimpleJsName();
    if (jsName == null || JsUtils.isValidJsIdentifier(jsName)) {
      return true;
    }
    if (item.isNative() && JsUtils.isValidJsQualifiedName(jsName)) {
      return true;
    }

    errorInvalidName(jsName, "name", item);
    return false;
  }

  private <T extends HasJsNameInfo & HasSourcePosition & HasReadableDescription>
      boolean checkJsNamespace(T item) {
    String jsNamespace = item.getJsNamespace();
    if (jsNamespace == null
        || JsUtils.isGlobal(jsNamespace)
        || JsUtils.isValidJsQualifiedName(jsNamespace)) {
      return true;
    }

    errorInvalidName(jsNamespace, "namespace", item);
    return false;
  }

  private <T extends HasJsNameInfo & HasSourcePosition & HasReadableDescription>
      void errorInvalidName(String name, String nameType, T item) {
    if (name.isEmpty()) {
      problems.error(
          item.getSourcePosition(),
          "'%s' cannot have an empty %s.",
          item.getReadableDescription(),
          nameType);
    } else {
      problems.error(
          item.getSourcePosition(),
          "'%s' has invalid %s '%s'.",
          item.getReadableDescription(),
          nameType,
          name);
    }
  }

  private void checkMethodParameters(Method method) {
    if (checkWasmRestrictions) {
      // TODO(b/317164851): Reconsider when all the .setIgnoreXXXX is rethought.
      return;
    }
    // TODO(rluble): When overriding is included in the AST representation, add the relevant checks,
    // i.e. that a parameter can not change from optional into non optional in an override.
    boolean hasOptionalParameters = false;
    MethodDescriptor methodDescriptor = method.getDescriptor();

    int numberOfParameters = method.getParameters().size();
    Variable varargsParameter = method.getVarargsParameter();
    if (!methodDescriptor.isJsMethodVarargs() && !methodDescriptor.isOrOverridesJsMethod()) {
      // Consider the varargs parameter to be a JsVarargs if this method overrides a JsMethod but
      // it is not a JsMethod itself, just with the purpose to avoid reporting an error when
      // there is a JsOptional parameters before a varargs and the JsMethod becomes a regular
      // method due to signature incompatibility.
      varargsParameter = null;
    }
    for (int i = 0; i < numberOfParameters; i++) {
      Variable parameter = method.getParameters().get(i);
      ParameterDescriptor parameterDescriptor = methodDescriptor.getParameterDescriptors().get(i);
      TypeDescriptor parameterTypeDescriptor = parameterDescriptor.getTypeDescriptor();
      if (parameterDescriptor.isJsOptional()) {
        if (methodDescriptor.getEnclosingTypeDescriptor().getTypeDeclaration().isJavaRecord()
            && methodDescriptor.isJsConstructor()) {
          problems.error(
              method.getSourcePosition(),
              "Record component '%s' cannot be JsOptional.",
              parameter.getName());
          continue;
        }
        if (parameterTypeDescriptor.isPrimitive()) {
          problems.error(
              method.getSourcePosition(),
              "JsOptional parameter '%s' in method '%s' cannot be of a primitive type.",
              parameter.getName(),
              method.getReadableDescription());
          continue;
        }

        if (!parameterTypeDescriptor.isNullable()) {
          problems.error(
              method.getSourcePosition(),
              "JsOptional parameter '%s' in method '%s' has to be nullable.",
              parameter.getName(),
              method.getReadableDescription());
          continue;
        }

        if (parameter == varargsParameter) {
          problems.error(
              method.getSourcePosition(),
              "JsOptional parameter '%s' in method '%s' cannot be a varargs parameter.",
              parameter.getName(),
              method.getReadableDescription());
        }
        hasOptionalParameters = true;
        continue;
      }
      if (hasOptionalParameters && parameter != varargsParameter) {
        problems.error(
            method.getSourcePosition(),
            "JsOptional parameter '%s' in method '%s' cannot precede parameters that are not "
                + "JsOptional.",
            method.getParameters().get(i - 1).getName(),
            method.getReadableDescription());
        break;
      }
    }
    if (hasOptionalParameters
        && !methodDescriptor.isJsConstructor()
        && !methodDescriptor.isJsFunction()
        // Allow parameters to be marked @JsOptional even if we decide that a method will not
        // be considered a JsMethod due to having a different signature than a JsMethod it
        // overrides.
        && !methodDescriptor.isOrOverridesJsMethod()) {
      problems.error(
          method.getSourcePosition(),
          "JsOptional parameter in '%s' can only be declared in a JsMethod, a JsConstructor or a "
              + "JsFunction.",
          method.getReadableDescription());
    }

    // Check that parameters that are declared JsOptional in overridden methods remain JsOptional.
    for (MethodDescriptor overriddenMethodDescriptor :
        methodDescriptor.getJavaOverriddenMethodDescriptors()) {
      var overriddenMethodParameterDescriptors =
          overriddenMethodDescriptor.getParameterDescriptors();
      for (int i = 0; i < overriddenMethodParameterDescriptors.size(); i++) {
        var overriddenParameter = overriddenMethodParameterDescriptors.get(i);
        if (!overriddenParameter.isJsOptional()) {
          continue;
        }
        var parameter = methodDescriptor.getParameterDescriptors().get(i);
        if (!parameter.isJsOptional()) {
          problems.error(
              method.getSourcePosition(),
              "Method '%s' should declare parameter '%s' as JsOptional.",
              method.getReadableDescription(),
              method.getParameters().get(i).getName());
          return;
        }
      }
    }
  }

  private boolean checkJsConstructors(Type type) {
    if (type.isNative()) {
      return true;
    }

    if (!type.getDeclaration().hasJsConstructor()) {
      return true;
    }

    List<MethodDescriptor> jsConstructorDescriptors =
        type.getDeclaration().getJsConstructorMethodDescriptors();
    if (jsConstructorDescriptors.size() > 1) {
      problems.error(
          type.getSourcePosition(),
          "More than one JsConstructor exists for '%s'.",
          type.getReadableDescription());
      return false;
    }

    MethodDescriptor jsConstructorDescriptor = jsConstructorDescriptors.getFirst();
    MethodDescriptor primaryConstructorDescriptor = getPrimaryConstructorDescriptor(type);
    // Due to b/459533098, we compare constructor descriptors by signature instead of by
    // reference.
    if (primaryConstructorDescriptor == null
        || !primaryConstructorDescriptor.isSameSignature(jsConstructorDescriptor)) {
      problems.error(
          type.getSourcePosition(),
          "JsConstructor '%s' can be a JsConstructor only if all other constructors in the class "
              + "delegate to it.",
          jsConstructorDescriptor.getReadableDescription());
      return false;
    }

    // TODO(b/129550499): Remove this check once NormalizeConstructors is fixed to handle arbitrary
    // constructor delegation chains for JsConstructor classes.
    for (Method constructor : type.getConstructors()) {
      if (constructor.getDescriptor().isJsConstructor()) {
        continue;
      }
      MethodDescriptor delegatedConstructor =
          AstUtils.getConstructorInvocation(constructor).getTarget();
      if (delegatedConstructor == null || !delegatedConstructor.isJsConstructor()) {
        problems.error(
            type.getSourcePosition(),
            "Constructor '%s' should delegate to the JsConstructor '%s'. (b/129550499)",
            constructor.getReadableDescription(),
            jsConstructorDescriptor.getReadableDescription());
        return false;
      }
    }

    // Only Java code is checked; the code emitted by the Kotlin block decomposer before this() or
    // super() is restrictive enough (no references to the instance, only temporaries holding the
    // arguments) and properly supported.
    if (type.getDeclaration().getSourceLanguage() == SourceLanguage.JAVA) {
      type.getConstructors().forEach(c -> checkNoCodeBeforeConstructorInvocation(type, c));
    }

    return true;
  }

  @Nullable
  private static MethodDescriptor getPrimaryConstructorDescriptor(final Type type) {
    if (!type.hasConstructors()) {
      return type.getDeclaration().getDeclaredMethodDescriptors().stream()
          .filter(MethodDescriptor::isConstructor)
          .collect(onlyElement());
    }

    var primaryConstructor = type.getPrimaryConstructor();
    return primaryConstructor != null ? primaryConstructor.getDescriptor() : null;
  }

  private void checkJsConstructorSubtype(Type type) {
    if (type.isNative()) {
      return;
    }

    if (!type.getDeclaration().isJsConstructorSubtype()) {
      return;
    }

    if (!type.getDeclaration().hasJsConstructor()) {
      problems.error(
          type.getSourcePosition(),
          "Class '%s' should have a JsConstructor.",
          type.getReadableDescription());
      return;
    }

    List<MethodDescriptor> superJsConstructorMethodDescriptors =
        type.getSuperTypeDescriptor().getTypeDeclaration().getJsConstructorMethodDescriptors();

    Method jsConstructor = type.getMethod(MethodDescriptor::isJsConstructor);
    if (jsConstructor == null) {
      // The JsConstructor is the implicit constructor and delegates to the target of the implicit
      // super() call.
      MethodDescriptor implicitJsConstructorDescriptor =
          type.getDeclaration().getJsConstructorMethodDescriptors().getFirst();
      if (!type.getImplicitSuperCallTarget().isJsConstructor()) {
        problems.error(
            type.getSourcePosition(),
            "Implicit JsConstructor '%s' can only delegate to super JsConstructor '%s'.",
            implicitJsConstructorDescriptor.getReadableDescription(),
            superJsConstructorMethodDescriptors.getFirst().getReadableDescription());
      }
      return;
    }

    // At this point the JsConstructor is the primary constructor, so it either has an explicit
    // super() call or an implicit one.
    MethodCall superCall = AstUtils.getConstructorInvocation(jsConstructor);
    MethodDescriptor delegatedSuperConstructor =
        superCall != null ? superCall.getTarget() : type.getImplicitSuperCallTarget();
    if (!delegatedSuperConstructor.isJsConstructor()) {
      problems.error(
          jsConstructor.getSourcePosition(),
          "JsConstructor '%s' can only delegate to super JsConstructor '%s'.",
          jsConstructor.getDescriptor().getReadableDescription(),
          superJsConstructorMethodDescriptors.getFirst().getReadableDescription());
    }
  }

  /**
   * Checks that constructors of Java classes with a JsConstructor do not use flexible constructor
   * bodies.
   *
   * <p>The code of these constructors is split around the this() or super() call when it is
   * emitted, i.e. into the factory method and the $ctor method for this(), or around the es6
   * super() call. Hence no statements are allowed before the call, and the arguments of the call
   * cannot reference the instance. Kotlin does not have flexible constructor bodies and the code
   * that its frontend emits before these calls only computes their arguments.
   */
  private void checkNoCodeBeforeConstructorInvocation(Type type, Method constructor) {
    ExpressionStatement ctorCallStatement = AstUtils.getConstructorInvocationStatement(constructor);
    if (ctorCallStatement == null) {
      return;
    }
    MethodCall ctorCall = AstUtils.getConstructorInvocation(ctorCallStatement);
    String callName = ctorCall.getTarget().isMemberOf(type.getDeclaration()) ? "this()" : "super()";
    List<Statement> statements = constructor.getBody().getStatements();
    if (statements.indexOf(ctorCallStatement) > 0) {
      problems.error(
          statements.getFirst().getSourcePosition(),
          "Constructor '%s' in a class with a JsConstructor cannot have statements before '%s'.",
          constructor.getDescriptor().getReadableDescription(),
          callName);
    }

    // The qualifier and the arguments of the call are also evaluated before the instance exists.
    Stream.concat(Stream.ofNullable(ctorCall.getQualifier()), ctorCall.getArguments().stream())
        .forEach(expression ->
            expression.accept(
                // Visits nested types since they can also reference the instance being
                // constructed.
                new AbstractVisitor(NestedTypeTraversal.VISIT) {
                  @Override
                  public void exitThisReference(ThisReference thisReference) {
                    if (thisReference
                        .getTypeDescriptor()
                        .hasSameRawType(type.getTypeDescriptor())) {
                      problems.error(
                          ctorCallStatement.getSourcePosition(),
                          "Constructor '%s' in a class with a JsConstructor cannot reference "
                              + "'this' before calling '%s'.",
                          constructor.getDescriptor().getReadableDescription(),
                          callName);
                    }
                  }
                }));
  }

  private boolean checkJsPropertyAccessor(Method method) {
    MethodDescriptor methodDescriptor = method.getDescriptor();
    JsMemberType memberType = methodDescriptor.getJsInfo().getJsMemberType();

    if (methodDescriptor.getSimpleJsName() == null) {
      checkArgument(memberType.isPropertyAccessor());
      problems.error(
          method.getSourcePosition(),
          "JsProperty '%s' should either follow Java Bean naming conventions or provide a name.",
          method.getReadableDescription());
      return false;
    }

    switch (memberType) {
      case UNDEFINED_ACCESSOR ->
          problems.error(
              method.getSourcePosition(),
              "JsProperty '%s' should have a correct property accessor signature.",
              method.getReadableDescription());
      case GETTER -> {
        TypeDescriptor returnTypeDescriptor = methodDescriptor.getReturnTypeDescriptor();
        if (methodDescriptor.getJsInfo().getJsName() == null
            && startsWithCamelCase(methodDescriptor.getName(), "is")
            && !TypeDescriptors.isPrimitiveBoolean(returnTypeDescriptor)) {
          problems.error(
              method.getSourcePosition(),
              "JsProperty '%s' cannot have a non-boolean return.",
              method.getReadableDescription());
        }
      }
      case SETTER -> {
        if (methodDescriptor.isVarargs()) {
          problems.error(
              method.getSourcePosition(),
              "JsProperty '%s' cannot have a vararg parameter.",
              method.getReadableDescription());
        }
      }
      default -> {}
    }

    return true;
  }

  @CanIgnoreReturnValue
  private boolean checkJsPropertyConsistency(
      SourcePosition sourcePosition, JsPropertyAccessorPair pair) {
    MethodDescriptor setter = pair.setter();
    MethodDescriptor getter = pair.getter();

    ImmutableList<TypeDescriptor> setterParams = setter.getParameterTypeDescriptors();
    if (!getter.getReturnTypeDescriptor().isSameBaseType(setterParams.getFirst())) {
      problems.error(
          sourcePosition,
          "JsProperty setter '%s' and getter '%s' cannot have inconsistent types.",
          setter.getReadableDescription(),
          getter.getReadableDescription());
      return false;
    }
    return true;
  }

  /**
   * Checks whether a type accidentally overrides a JsMethod with another of different signature
   * creating a name collision.
   */
  private void checkNameCollisions(Type type) {
    Multimap<String, MemberDescriptor> instanceJsMembersByName =
        collectInstanceNames(type.getTypeDescriptor());
    Multimap<String, MemberDescriptor> staticJsMembersByName =
        collectStaticNames(type.getTypeDescriptor());

    ImmutableMap<MemberDescriptor, SourcePosition> sourcePositionByDescriptor =
        type.getMembers().stream()
            .filter(Predicates.not(Member::isInitializerBlock))
            .filter(m -> m.getDescriptor().isJsMember())
            .collect(toImmutableMap(Member::getDescriptor, Member::getSourcePosition));

    checkNameCollisions(type, sourcePositionByDescriptor, instanceJsMembersByName);
    checkNameCollisions(type, sourcePositionByDescriptor, staticJsMembersByName);
  }

  private void checkNameCollisions(
      Type type,
      Map<MemberDescriptor, SourcePosition> sourcePositionsByDescriptor,
      Multimap<String, MemberDescriptor> membersByJsName) {
    for (Entry<String, Collection<MemberDescriptor>> entry : membersByJsName.asMap().entrySet()) {
      String name = entry.getKey();
      if (name == null || !JsUtils.isValidJsIdentifier(name)) {
        // Don't check for collisions if the jsname is invalid, as validity of the names is
        // checked independently.
        continue;
      }

      Collection<MemberDescriptor> potentiallyCollidingMembers = entry.getValue();
      if (potentiallyCollidingMembers.size() < 2) {
        // At most one member, so no collision is possible.
        continue;
      }

      // At this point potentiallyCollidingMembers has members for the current type and super types
      // that are not overrides of each other but have the same js name.

      // We select the last member on this list to prefer a member for current type, which we have
      // the source position of, so that we can report the error line accurately for the most
      // common case, which is when the conflict happens due to a member of the current type.
      MemberDescriptor memberDescriptor = Iterables.getLast(potentiallyCollidingMembers);

      // If the member has a source position use it; otherwise the conflict was introduced by
      // subclassing supertypes, hence use the type source position to report the error.
      SourcePosition sourcePosition =
          sourcePositionsByDescriptor.getOrDefault(memberDescriptor, type.getSourcePosition());

      checkNameCollisions(sourcePosition, memberDescriptor, potentiallyCollidingMembers);
    }
  }

  private void checkNameCollisions(
      SourcePosition sourcePosition,
      MemberDescriptor memberDescriptor,
      Collection<MemberDescriptor> potentiallyCollidingMembers) {
    // At this point memberDescriptor is the last member in potentiallyCollidingMembers, so
    // select a different one to check for collisions and report the error.

    // We are currently selecting the first member, which in the case of multiple colliding members
    // it would potentially be the furthest up the hierarchy since supers are collected first. This
    // might result in suboptimal error messages in the unlikely situation that there are multiple
    // collisions on a name that happen up in the hierarchy and the collision is not detected
    // in other types.
    MemberDescriptor potentiallyCollidingMember = potentiallyCollidingMembers.iterator().next();
    checkState(memberDescriptor != potentiallyCollidingMember);

    if (potentiallyCollidingMembers.size() == 2
        && JsPropertyAccessorPair.isMatchingPair(memberDescriptor, potentiallyCollidingMember)) {
      checkJsPropertyConsistency(
          sourcePosition,
          JsPropertyAccessorPair.create(memberDescriptor, potentiallyCollidingMember));
      return;
    }

    // Emit the colliding method descriptors in way that is independent on the order in which the
    // frontend provides the methods.
    var collidingMemberDescriptions =
        potentiallyCollidingMembers.stream()
            .map(MemberDescriptor::getReadableDescription)
            .sorted()
            .map(s -> "'" + s + "'")
            .collect(toImmutableList());
    problems.error(
        sourcePosition,
        "%s and %s cannot %s use the same JavaScript name '%s'.",
        String.join(
            ", ", collidingMemberDescriptions.subList(0, collidingMemberDescriptions.size() - 1)),
        collidingMemberDescriptions.getLast(),
        potentiallyCollidingMembers.size() == 2 ? "both" : "all",
        memberDescriptor.getSimpleJsName());
  }

  private static boolean isInstanceJsMember(MemberDescriptor memberDescriptor) {
    return memberDescriptor.isInstanceMember()
        && memberDescriptor.isJsMember()
        && !memberDescriptor.isSynthetic();
  }

  private static boolean isStaticJsMember(MemberDescriptor memberDescriptor) {
    // Constructors are checked specifically to give a better error message.
    return memberDescriptor.isStatic()
        && memberDescriptor.isJsMember()
        && !memberDescriptor.isSynthetic();
  }

  private static Multimap<String, MemberDescriptor> collectInstanceNames(
      DeclaredTypeDescriptor typeDescriptor) {
    LinkedHashMultimap<String, MemberDescriptor> instanceJsMembersByName =
        LinkedHashMultimap.create();
    collectInstanceNames(typeDescriptor, instanceJsMembersByName);
    return instanceJsMembersByName;
  }

  private static void collectInstanceNames(
      DeclaredTypeDescriptor typeDescriptor,
      Multimap<String, MemberDescriptor> instanceJsMembersByName) {
    if (typeDescriptor == null) {
      return;
    }

    typeDescriptor
        .getSuperTypesStream()
        .forEach(t -> collectInstanceNames(t, instanceJsMembersByName));
    for (MemberDescriptor member : typeDescriptor.getDeclaredMemberDescriptors()) {
      if (isInstanceJsMember(member)) {
        addMember(instanceJsMembersByName, member);
      }
    }
  }

  private static Multimap<String, MemberDescriptor> collectStaticNames(
      DeclaredTypeDescriptor typeDescriptor) {
    Multimap<String, MemberDescriptor> staticMembersByName = LinkedHashMultimap.create();
    for (MemberDescriptor member : typeDescriptor.getDeclaredMemberDescriptors()) {
      if (isStaticJsMember(member)) {
        addMember(staticMembersByName, member);
      }
    }
    return staticMembersByName;
  }

  private static void addMember(
      Multimap<String, MemberDescriptor> memberByMemberName, MemberDescriptor member) {
    String name = member.getSimpleJsName();

    // Remove methods that overridden by this member to keep only one representative method
    // for each override signature in the collision list;
    Collection<MemberDescriptor> members = memberByMemberName.get(name);
    if (!member.isNative() || !member.getEnclosingTypeDescriptor().isInterface()) {
      // To achieve  what we call "one live implementation" rule, only remove overrides for
      // (1) non-native methods since member will be added as a representative override for that
      // name; and (2) from native methods if it is a class, since those explicitly remove the
      // conflict.

      // Match also the declaration to allow for the cases in which the types in kotlin and
      // Java disagree. For example MyList<String>.contains(String) needs to be considered an
      // override of List<String>.contains(Object).
      members.removeIf(m ->
          isCompatibleOverride(member, m)
              || isCompatibleOverride(member.getDeclarationDescriptor(), m));
    }

    // Don't collect native members since those are never involved in collisions.
    if (!member.isNative()) {
      members.add(member);
    }
  }

  private static boolean isCompatibleOverride(
      MemberDescriptor member, MemberDescriptor potentiallyOverriddenMember) {
    if (!member.isMethod() || !potentiallyOverriddenMember.isMethod()) {
      return false;
    }

    // TODO(b/254859483): Remove getDeclarationDescriptor in the next line and in the return
    // statement once this is fixed. The treatment of methods like Collections.contains(Object) as
    // being overridden by SomeCollectionSubclass.contains(T) breaks the check here since there
    // is an inconsistency on whether they are considered overrides and whether they inherit the
    // JsInfo.
    MethodDescriptor method = (MethodDescriptor) member.getDeclarationDescriptor();
    MethodDescriptor potentiallyOverriddenMethod = (MethodDescriptor) potentiallyOverriddenMember;
    return (method.isOverride(potentiallyOverriddenMethod)
            || method.isOverride(potentiallyOverriddenMethod.getDeclarationDescriptor()))
        && method.canInheritsJsInfoFrom(potentiallyOverriddenMethod);
  }

  private void checkUnusableByJs(Member member) {
    if (isUnusableByJsSuppressed(member.getDescriptor())) {
      return;
    }

    if (member.isField()) {
      FieldDescriptor fieldDescriptor = (FieldDescriptor) member.getDescriptor();
      TypeDescriptor fieldTypeDescriptor = fieldDescriptor.getTypeDescriptor();
      warnIfUnusableByJs(
          fieldTypeDescriptor,
          String.format("Type '%s' of field", fieldTypeDescriptor.getReadableDescription()),
          member);
    }

    if (member.isMethod()) {
      Method method = (Method) member;

      TypeDescriptor returnTypeDescriptor = method.getDescriptor().getReturnTypeDescriptor();
      warnIfUnusableByJs(returnTypeDescriptor, "Return type of", member);

      Variable varargsParameter = method.getJsVarargsParameter();
      Streams.forEachPair(
          method.getParameters().stream(),
          method.getDescriptor().getParameterDescriptors().stream(),
          (parameter, parameterDescriptor) -> {
            if (!isUnusableByJsSuppressed(parameterDescriptor)) {
              TypeDescriptor parameterTypeDescriptor =
                  parameter == varargsParameter
                      ? ((ArrayTypeDescriptor) parameter.getTypeDescriptor())
                          .getComponentTypeDescriptor()
                      : parameter.getTypeDescriptor();
              String prefix = String.format("Type of parameter '%s' in", parameter.getName());
              warnIfUnusableByJs(parameterTypeDescriptor, prefix, member);
            }
          });
    }
  }

  private static boolean isUnusableByJsSuppressed(HasAnnotations node) {
    return node.isWarningSuppressed("unusable-by-js");
  }

  private void warnIfUnusableByJs(TypeDescriptor typeDescriptor, String prefix, Member member) {
    // TODO(b/499380520): Consolidate with type boundary checks on the WASM side.
    if (typeDescriptor.canBeReferencedExternally() || checkWasmRestrictions) {
      return;
    }

    warnUnusableByJs(prefix, member);
  }

  private void warnUnusableByJs(String prefix, Member member) {
    // TODO(b/36362935): consider [unusable-by-js] (suppressible) errors instead of warnings.
    problems.warning(
        member.getSourcePosition(),
        "[unusable-by-js] %s '%s' is not usable by but exposed to JavaScript.",
        prefix,
        member.getReadableDescription());
    wasUnusableByJsWarningReported = true;
  }

  /**
   * Returns the readable description of the specified type preceded by the description of its kind
   * (see {@link #getTypeKindDescription}).
   */
  private static String getReadableDescriptionWithPrefix(TypeDeclaration typeDeclaration) {
    return getReadableDescriptionWithPrefix(typeDeclaration.toDescriptor());
  }

  /**
   * Returns the readable description of the specified type preceded by the description of its kind
   * (see {@link #getTypeKindDescription}).
   */
  private static String getReadableDescriptionWithPrefix(TypeDescriptor typeDescriptor) {
    return getTypeKindDescription(typeDescriptor)
        + "'"
        + typeDescriptor.getReadableDescription()
        + "'";
  }

  /**
   * Returns a description of the kind of the specified type, to be used before its name. For
   * example, native types may return "native JsType ".
   *
   * <p>The description is in lower case; it needs to be capitalized when it starts a sentence.
   */
  private static String getTypeKindDescription(TypeDescriptor typeDescriptor) {
    if (typeDescriptor.isJsEnum()) {
      if (typeDescriptor.isNative()) {
        return "native JsEnum ";
      }
      if (typeDescriptor.getJsEnumInfo().hasCustomValue()) {
        return "custom-valued JsEnum ";
      }
      return "non-custom-valued JsEnum ";
    }

    if (typeDescriptor.isNative()) {
      return "native JsType ";
    }

    if (AstUtils.isNonNativeJsEnumArray(typeDescriptor)) {
      return "JsEnum array ";
    }

    return "";
  }

  /**
   * Checks the specified {@link Type} structure for any reference to invalid type specializations
   * as specified by {@code isTypeSpecializationDisallowed} (which takes the declared type and its
   * specialized type).
   */
  private void checkAllowedTypes(
      Type type,
      BiPredicate<TypeDescriptor, TypeDescriptor> isTypeSpecializationDisallowed,
      String disallowedTypeDescription) {
    type.accept(
        new AbstractVisitor(NestedTypeTraversal.SKIP) {
          @Override
          public void exitType(Type type) {
            type.getSuperTypesStream()
                // Ignore the implicit `j.l.Enum` supertype of enums which is itself parameterized
                // by Enum and checking it here would reject every JsEnum declaration as an invalid
                // `Enum` parameterization.
                .filter(Predicates.not(TypeDescriptors::isJavaLangEnum))
                .forEach(superTypeDescriptor ->
                    errorIfDisallowedType(
                        superTypeDescriptor,
                        type.getSourcePosition(),
                        "Supertype of '%s'",
                        type.getReadableDescription()));
            checkTypeParameters(
                getDirectlyDeclaredTypeParameters(type.getDeclaration()),
                type.getSourcePosition(),
                type.getReadableDescription());
          }

          @Override
          public void exitVariable(Variable variable) {
            if (variable.isParameter()) {
              // Parameters are checked at the declaration site to give a better error message.
              return;
            }
            TypeDescriptor variableTypeDescriptor = variable.getTypeDescriptor();
            SourcePosition sourcePosition = variable.getSourcePosition();
            errorIfDisallowedType(
                variableTypeDescriptor,
                sourcePosition == SourcePosition.NONE ? getSourcePosition() : sourcePosition,
                "Variable '%s'",
                variable.getName());
          }

          @Override
          public void exitMethod(Method method) {
            checkMethodSignature(method, Predicates.not(this::isDisallowed));
            checkTypeParameters(
                method.getDescriptor().getTypeParameterTypeDescriptors(),
                method.getSourcePosition(),
                method.getReadableDescription());
          }

          @Override
          public void exitLocalFunctionDeclarationStatement(
              LocalFunctionDeclarationStatement localFunction) {
            checkMethodSignature(localFunction, Predicates.not(this::isDisallowed));
            checkTypeParameters(
                getDirectlyDeclaredTypeParameters(localFunction.getDescriptor()),
                localFunction.getSourcePosition(),
                localFunction.getReadableDescription());
          }

          @Override
          public void exitFunctionExpression(FunctionExpression functionExpression) {
            checkMethodSignature(functionExpression, Predicates.not(this::isDisallowed));
          }

          @Override
          public void exitField(Field field) {
            FieldDescriptor fieldDescriptor = field.getDescriptor();
            TypeDescriptor fieldTypeDescriptor = fieldDescriptor.getTypeDescriptor();
            errorIfDisallowedType(
                fieldTypeDescriptor,
                field.getSourcePosition(),
                "Field '%s'",
                field.getReadableDescription());
          }

          @Override
          public void exitFieldAccess(FieldAccess fieldAccess) {
            TypeDescriptor inferredTypeDescriptor = fieldAccess.getTypeDescriptor();
            TypeDescriptor declaredTypeDescriptor =
                fieldAccess.getTarget().getDeclarationDescriptor().getTypeDescriptor();
            if (inferredTypeDescriptor.equals(declaredTypeDescriptor)) {
              // No inference, the error will be given at declaration if needed.
              return;
            }
            errorIfDisallowedType(
                inferredTypeDescriptor,
                declaredTypeDescriptor,
                fieldAccess.getTarget().getEnclosingTypeDescriptor().getParameterization(),
                getSourcePosition(),
                "Reference to field '%s'",
                fieldAccess.getTarget().getReadableDescription());
          }

          @Override
          public void exitMethodCall(MethodCall methodCall) {
            if (isTruthComparableAssertionOnJsEnum(methodCall.getTarget())) {
              return;
            }
            if (!checkInvocationTypeArguments(methodCall)) {
              return;
            }
            if (methodCall.getTarget().isConstructor()) {
              // Constructors in MethodCall are `this(...)` or `super(...)` calls where the type is
              // already checked at the class or supertype declaration.
              return;
            }
            TypeDescriptor inferredTypeDescriptor =
                methodCall.getTarget().getReturnTypeDescriptor();
            TypeDescriptor declaredTypeDescriptor =
                methodCall.getTarget().getDeclarationDescriptor().getReturnTypeDescriptor();
            if (inferredTypeDescriptor.equals(declaredTypeDescriptor)) {
              // No inference, the error will be given at declaration if needed.
              return;
            }
            errorIfDisallowedType(
                inferredTypeDescriptor,
                declaredTypeDescriptor,
                methodCall.getTarget().getParameterization(),
                getSourcePosition(),
                "Returned type in call to method '%s'",
                methodCall.getTarget().getReadableDescription());
          }

          @Override
          public void exitNewArray(NewArray newArray) {
            ArrayTypeDescriptor newArrayTypeDescriptor = newArray.getTypeDescriptor();
            errorIfDisallowedType(
                newArrayTypeDescriptor,
                getSourcePosition(),
                "Array creation '%s'",
                // TODO(b/65465035): Emit the expression source position when it is tracked, and
                // avoid toString() in an AST nodes.
                newArray);
          }

          @Override
          public void exitNewInstance(NewInstance newInstance) {
            if (!checkInvocationTypeArguments(newInstance)) {
              return;
            }
            TypeDescriptor instanceTypeDescriptor = newInstance.getTypeDescriptor();
            errorIfDisallowedType(
                instanceTypeDescriptor,
                getSourcePosition(),
                "Object creation '%s'",
                // TODO(b/65465035): Emit the expression source position when it is tracked, and
                // avoid toString() in an AST nodes.
                newInstance);
          }

          private boolean checkInvocationTypeArguments(Invocation invocation) {
            boolean hasDisallowedTypeArguments = false;
            MethodDescriptor target = invocation.getTarget();
            Map<TypeVariable, TypeDescriptor> parameterization = target.getParameterization();
            for (var entry : target.getLocalParameterization().entrySet()) {
              TypeVariable typeParameter = entry.getKey();
              TypeDescriptor typeArgument = entry.getValue();
              hasDisallowedTypeArguments |=
                  errorIfDisallowedType(
                      typeArgument,
                      typeParameter,
                      parameterization,
                      getSourcePosition(),
                      "Type argument for '%s' of '%s'",
                      typeParameter.getReadableDescription(),
                      target.getReadableDescription());
            }
            return !hasDisallowedTypeArguments;
          }

          @Override
          public void exitInstanceOfExpression(InstanceOfExpression instanceOfExpression) {
            TypeDescriptor testTypeDescriptor = instanceOfExpression.getTestTypeDescriptor();
            if (isDisallowed(testTypeDescriptor)) {
              problems.error(
                  instanceOfExpression.getSourcePosition(),
                  "Cannot do instanceof against %s '%s'.",
                  disallowedTypeDescription,
                  testTypeDescriptor.getReadableDescription());
            }
          }

          @Override
          public void exitRecordPattern(RecordPattern recordPattern) {
            // The types of the variables in binding patterns are checked as all other variables.
            errorIfDisallowedType(
                recordPattern.getTypeDescriptor(), getSourcePosition(), "Record pattern");
          }

          @Override
          public void exitCastExpression(CastExpression castExpression) {
            TypeDescriptor castTypeDescriptor = castExpression.getCastTypeDescriptor();
            if (isDisallowed(castTypeDescriptor)) {
              // TODO(b/65465035): Emit the expression source position when it is tracked.
              problems.error(
                  getSourcePosition(),
                  "Cannot cast to %s '%s'.",
                  disallowedTypeDescription,
                  castTypeDescriptor.getReadableDescription());
            }
          }

          private void checkTypeParameters(
              List<TypeVariable> typeParameters,
              SourcePosition sourcePosition,
              String declarationDescription) {
            for (TypeVariable typeParameter : typeParameters) {
              errorIfDisallowedType(
                  typeParameter.getUpperBoundTypeDescriptor(),
                  sourcePosition,
                  "Bound of type parameter '%s' of '%s'",
                  typeParameter.getReadableDescription(),
                  declarationDescription);
            }
          }

          @FormatMethod
          @CanIgnoreReturnValue
          private boolean errorIfDisallowedType(
              TypeDescriptor typeDescriptor,
              SourcePosition sourcePosition,
              @FormatString String messagePrefixFormat,
              Object... messagePrefixArgs) {
            return errorIfDisallowedType(
                typeDescriptor,
                typeDescriptor,
                ImmutableMap.of(),
                sourcePosition,
                messagePrefixFormat,
                messagePrefixArgs);
          }

          @FormatMethod
          @CanIgnoreReturnValue
          private boolean errorIfDisallowedType(
              TypeDescriptor inferredTypeDescriptor,
              TypeDescriptor declaredTypeDescriptor,
              Map<TypeVariable, TypeDescriptor> parameterization,
              SourcePosition sourcePosition,
              @FormatString String messagePrefixFormat,
              Object... messagePrefixArgs) {
            if (hasDisallowedType(
                inferredTypeDescriptor,
                declaredTypeDescriptor,
                parameterization,
                isTypeSpecializationDisallowed)) {
              problems.error(
                  sourcePosition,
                  "%s cannot be of type '%s'.",
                  String.format(messagePrefixFormat, messagePrefixArgs),
                  inferredTypeDescriptor.getReadableDescription());
              return true;
            }
            return false;
          }

          private boolean isDisallowed(TypeDescriptor typeDescriptor) {
            return hasDisallowedType(
                typeDescriptor, typeDescriptor, isTypeSpecializationDisallowed);
          }
        });
  }

  /**
   * Returns the type parameters declared by a local function itself, excluding the ones of its
   * enclosing functions that are also part of its descriptor.
   */
  private static ImmutableList<TypeVariable> getDirectlyDeclaredTypeParameters(
      MethodDescriptor localFunctionDescriptor) {
    MethodDescriptor enclosingMethodDescriptor =
        localFunctionDescriptor.getEnclosingMethodDescriptor();
    if (enclosingMethodDescriptor == null) {
      return localFunctionDescriptor.getTypeParameterTypeDescriptors();
    }
    return localFunctionDescriptor.getTypeParameterTypeDescriptors().stream()
        .filter(
            Predicates.not(enclosingMethodDescriptor.getTypeParameterTypeDescriptors()::contains))
        .collect(toImmutableList());
  }

  private static ImmutableList<TypeVariable> getDirectlyDeclaredTypeParameters(
      TypeDeclaration typeDeclaration) {
    if (typeDeclaration.getTypeParameterDescriptors().isEmpty()) {
      return ImmutableList.of();
    }
    ImmutableSet<TypeVariable> enclosingTypeParameters =
        Stream.concat(
                Stream.ofNullable(typeDeclaration.getEnclosingTypeDeclaration())
                    .flatMap(t -> t.getTypeParameterDescriptors().stream()),
                Stream.iterate(
                        typeDeclaration.getEnclosingMethodDescriptor(),
                        Predicates.notNull(),
                        MethodDescriptor::getEnclosingMethodDescriptor)
                    .flatMap(m -> m.getTypeParameterTypeDescriptors().stream()))
            .collect(toImmutableSet());
    return typeDeclaration.getTypeParameterDescriptors().stream()
        .filter(Predicates.not(enclosingTypeParameters::contains))
        .collect(toImmutableList());
  }

  /**
   * Deeply checks the given type against the specified predicate. Returns {@code true} if the
   * predicate returns true for any type specialization, type argument, intersection component, or
   * array component.
   */
  private static boolean hasDisallowedType(
      TypeDescriptor inferredTypeDescriptor,
      TypeDescriptor declaredTypeDescriptor,
      BiPredicate<TypeDescriptor, TypeDescriptor> isTypeSpecializationDisallowed) {
    return hasDisallowedType(
        inferredTypeDescriptor,
        declaredTypeDescriptor,
        ImmutableMap.of(),
        isTypeSpecializationDisallowed);
  }

  private static boolean hasDisallowedType(
      TypeDescriptor inferredTypeDescriptor,
      TypeDescriptor declaredTypeDescriptor,
      Map<TypeVariable, TypeDescriptor> parameterization,
      BiPredicate<TypeDescriptor, TypeDescriptor> isTypeSpecializationDisallowed) {
    if (declaredTypeDescriptor instanceof TypeVariable typeParameter
        && !typeParameter.isWildcardOrCapture()
        && !parameterization.isEmpty()) {
      TypeDescriptor upperBound = typeParameter.getUpperBoundTypeDescriptor();
      TypeDescriptor specializedUpperBound = upperBound.specializeTypeVariables(parameterization);
      if (!upperBound.equals(specializedUpperBound)
          && hasDisallowedType(
              inferredTypeDescriptor,
              TypeVariable.createWildcardWithUpperBound(specializedUpperBound),
              isTypeSpecializationDisallowed)) {
        return true;
      }
    }

    if (isTypeSpecializationDisallowed.test(declaredTypeDescriptor, inferredTypeDescriptor)) {
      return true;
    }

    if (inferredTypeDescriptor instanceof IntersectionTypeDescriptor intersectionTypeDescriptor) {
      return intersectionTypeDescriptor.getIntersectionTypeDescriptors().stream()
          .anyMatch(
              component -> hasDisallowedType(component, component, isTypeSpecializationDisallowed));
    }

    if (inferredTypeDescriptor.isArray()) {
      ArrayTypeDescriptor inferredArrayTypeDescriptor =
          (ArrayTypeDescriptor) inferredTypeDescriptor;
      return hasDisallowedType(
          inferredArrayTypeDescriptor.getComponentTypeDescriptor(),
          declaredTypeDescriptor.isArray()
              ? ((ArrayTypeDescriptor) declaredTypeDescriptor).getComponentTypeDescriptor()
              : inferredArrayTypeDescriptor.getComponentTypeDescriptor(),
          parameterization,
          isTypeSpecializationDisallowed);
    }

    if (inferredTypeDescriptor instanceof TypeVariable wildcard
        && wildcard.isWildcard()
        && !wildcard.isUnbound()) {
      TypeDescriptor bound =
          wildcard.getLowerBoundTypeDescriptor() != null
              ? wildcard.getLowerBoundTypeDescriptor()
              : wildcard.getUpperBoundTypeDescriptor();
      return hasDisallowedType(
          bound, declaredTypeDescriptor, parameterization, isTypeSpecializationDisallowed);
    }

    if (inferredTypeDescriptor instanceof DeclaredTypeDescriptor descriptor
        && descriptor.hasTypeArguments()) {
      List<TypeDescriptor> inferredTypeArguments = descriptor.getTypeArgumentDescriptors();
      List<TypeVariable> typeParameters =
          descriptor.getTypeDeclaration().getTypeParameterDescriptors();
      Map<TypeVariable, TypeDescriptor> typeArgumentParameterization =
          descriptor.getParameterization();
      List<TypeDescriptor> declaredTypeArguments =
          declaredTypeDescriptor instanceof DeclaredTypeDescriptor declared
                  && declared.hasTypeArguments()
                  && declared.getTypeDeclaration().equals(descriptor.getTypeDeclaration())
              ? declared.getTypeArgumentDescriptors()
              : null;
      for (int typeArgIndex = 0; typeArgIndex < inferredTypeArguments.size(); typeArgIndex++) {
        TypeDescriptor inferredTypeArgument = inferredTypeArguments.get(typeArgIndex);
        if (hasDisallowedType(
                inferredTypeArgument,
                typeParameters.get(typeArgIndex),
                typeArgumentParameterization,
                isTypeSpecializationDisallowed)
            || (declaredTypeArguments != null
                && hasDisallowedType(
                    inferredTypeArgument,
                    declaredTypeArguments.get(typeArgIndex),
                    parameterization,
                    isTypeSpecializationDisallowed))) {
          return true;
        }
      }
    }
    return false;
  }

  // TODO(b/577834252): Remove once Truth or callers are migrated.
  private static boolean isTruthComparableAssertionOnJsEnum(MethodDescriptor target) {
    MethodDescriptor declaration = target.getDeclarationDescriptor();
    return switch (declaration.getQualifiedBinaryName()) {
          case "com.google.common.truth.Truth.assertThat" ->
              declaration.getSignature().equals("assertThat(java.lang.Comparable)");
          case "com.google.common.truth.StandardSubjectBuilder.that" ->
              declaration.getSignature().equals("that(java.lang.Comparable)");
          default -> false;
        }
        && !target.getTypeArgumentTypeDescriptors().isEmpty()
        && target.getTypeArgumentTypeDescriptors().getFirst().isJsEnum();
  }

  /**
   * Checks the type conversions implied by pattern matching.
   *
   * <p>Pattern matching, in both {@code instanceof} expressions and switch cases, is desugared
   * after the checks are performed, hence the conversions that the desugared code would perform,
   * i.e. converting the matched value, or the record component, to the type of the pattern, are
   * checked here explicitly (see {@link DesugarInstanceOfPatterns}).
   */
  private static void checkPatternMatching(Type type, PatternConversionChecker checker) {
    type.accept(
        new AbstractVisitor(NestedTypeTraversal.SKIP) {
          @Override
          public void exitPattern(Pattern pattern) {
            if (pattern instanceof AnyPattern) {
              // `_` matches any value without converting it.
              return;
            }
            HasSourcePosition hasSourcePosition =
                (HasSourcePosition) getParent(HasSourcePosition.class::isInstance);
            checker.check(
                pattern.getTypeDescriptor(),
                getMatchedTypeDescriptor(pattern),
                hasSourcePosition.getSourcePosition());
          }

          /** Returns the type of the value that is matched against {@code pattern}. */
          private TypeDescriptor getMatchedTypeDescriptor(Pattern pattern) {
            return switch (getParent()) {
              case PatternMatchExpression patternMatchExpression ->
                  patternMatchExpression.getExpression().getTypeDescriptor();
              case RecordPattern recordPattern ->
                  recordPattern
                      .getTypeDescriptor()
                      .getRecordComponentAccessors()
                      .get(recordPattern.getNestedPatterns().indexOf(pattern))
                      .getReturnTypeDescriptor();
              case SwitchCasePattern unused ->
                  ((SwitchConstruct<?>) getParent(SwitchConstruct.class::isInstance))
                      .getExpression()
                      .getTypeDescriptor();
              default ->
                  throw new IllegalStateException("Unexpected pattern parent " + getParent());
            };
          }
        });
  }

  /** Checks the type conversions implied by pattern matching. */
  private interface PatternConversionChecker {
    void check(
        TypeDescriptor toTypeDescriptor,
        TypeDescriptor fromTypeDescriptor,
        SourcePosition sourcePosition);
  }
}
