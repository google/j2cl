/*
 * Copyright 2015 Google Inc.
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
package com.google.j2cl.transpiler.ast;

import static com.google.common.base.Preconditions.checkArgument;
import static com.google.common.base.Preconditions.checkNotNull;
import static com.google.common.base.Preconditions.checkState;
import static com.google.common.base.Predicates.not;
import static com.google.common.base.Predicates.notNull;
import static com.google.common.collect.ImmutableList.toImmutableList;

import com.google.common.base.Splitter;
import com.google.common.collect.ImmutableList;
import com.google.common.collect.Iterables;
import com.google.j2cl.common.SourcePosition;
import com.google.j2cl.common.visitor.NestedTypeTraversal;
import com.google.j2cl.transpiler.ast.FieldDescriptor.FieldOrigin;
import com.google.j2cl.transpiler.ast.MethodDescriptor.MethodOrigin;
import com.google.j2cl.transpiler.ast.MethodDescriptor.ParameterDescriptor;
import com.google.j2cl.transpiler.ast.TypeDeclaration.Kind;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.function.Function;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import javax.annotation.Nullable;

/** Utility functions to manipulate J2CL AST. */
public final class AstUtils {

  /** Returns the loadModules method descriptor for a particular type */
  public static MethodDescriptor getLoadModulesDescriptor(DeclaredTypeDescriptor typeDescriptor) {
    return MethodDescriptor.builder()
        .setStatic(true)
        .setEnclosingTypeDescriptor(typeDescriptor)
        .setName(MethodDescriptor.LOAD_MODULES_METHOD_NAME)
        .setOrigin(MethodOrigin.SYNTHETIC_CLASS_INITIALIZER)
        .setOriginalJsInfo(typeDescriptor.isNative() ? JsInfo.OVERLAY : JsInfo.RAW)
        .build();
  }

  /** Create default constructor MethodDescriptor. */
  public static MethodDescriptor createImplicitConstructorDescriptor(
      DeclaredTypeDescriptor enclosingTypeDescriptor) {
    // Do not mark the implicit constructor as synthetic. Implicit members are never marked as
    // synthetic because the usage sites have to agree, and they don't have the information of
    // whether they are synthesized or not.
    return MethodDescriptor.builder()
        .setVisibility(
            getImplicitConstructorVisibility(enclosingTypeDescriptor.getTypeDeclaration()))
        .setEnclosingTypeDescriptor(enclosingTypeDescriptor)
        .setConstructor(true)
        .build();
  }

  private static Visibility getImplicitConstructorVisibility(TypeDeclaration typeDeclaration) {
    return typeDeclaration.isEnum() ? Visibility.PRIVATE : typeDeclaration.getVisibility();
  }

  /**
   * Returns the constructor invocation (super call or this call) in a specified constructor, or
   * returns null if it does not have one.
   */
  @Nullable
  public static ExpressionStatement getConstructorInvocationStatement(Method method) {
    for (Statement statement : method.getBody().getStatements()) {
      if (isConstructorInvocationStatement(statement)) {
        return (ExpressionStatement) statement;
      }
    }
    return null;
  }

  /** Returns true if {@code statement} is a constructor invocation statement. */
  public static boolean isConstructorInvocationStatement(Statement statement) {
    return statement instanceof ExpressionStatement expressionStatement
        && expressionStatement.getExpression() instanceof MethodCall methodCall
        && methodCall.getTarget().isConstructor();
  }

  /**
   * Returns the constructor invocation (super call or this call) in a specified constructor, or
   * returns null if it does not have one.
   */
  @Nullable
  public static MethodCall getConstructorInvocation(Method method) {
    ExpressionStatement statement = getConstructorInvocationStatement(method);
    if (statement == null) {
      return null;
    }
    return getConstructorInvocation(statement);
  }

  /**
   * Returns the constructor invocation (super call or this call) in a specified constructor
   * invocation statement.
   */
  public static MethodCall getConstructorInvocation(ExpressionStatement statement) {
    checkArgument(isConstructorInvocationStatement(statement));
    MethodCall methodCall = (MethodCall) statement.getExpression();
    checkArgument(methodCall.getTarget().isConstructor());
    return methodCall;
  }

  /** Returns whether the specified constructor has a this() call. */
  public static boolean hasThisCall(Method method) {
    MethodCall constructorInvocation = getConstructorInvocation(method);
    return constructorInvocation != null
        && constructorInvocation.getTarget().inSameTypeAs(method.getDescriptor());
  }

  /** Returns whether the specified constructor has a super() call. */
  public static boolean hasSuperCall(Method method) {
    MethodCall constructorInvocation = getConstructorInvocation(method);
    return constructorInvocation != null
        && !constructorInvocation.getTarget().inSameTypeAs(method.getDescriptor());
  }

  /** Returns whether the specified constructor has a this() or a super() call. */
  public static boolean hasConstructorInvocation(Method method) {
    MethodCall constructorInvocation = getConstructorInvocation(method);
    return constructorInvocation != null;
  }

  /**
   * Creates forwarding method {@code fromMethodDescriptor} that delegates to {@code
   * toMethodDescriptor}, e.g.
   *
   * <p>fromMethodDescriptor (args) { return this.toMethodDescriptor(args); }
   */
  public static Method createForwardingMethod(
      SourcePosition sourcePosition,
      Expression qualifier,
      MethodDescriptor fromMethodDescriptor,
      MethodDescriptor toMethodDescriptor,
      String jsDocDescription) {
    List<Variable> parameters =
        createParameterVariables(fromMethodDescriptor.getParameterDescriptors());

    Statement statement =
        createForwardingStatement(
            sourcePosition,
            qualifier,
            toMethodDescriptor,
            /* isStaticDispatch= */ false,
            parameters.stream().map(Variable::createReference).collect(toImmutableList()),
            fromMethodDescriptor.getReturnTypeDescriptor());
    return Method.builder()
        .setMethodDescriptor(fromMethodDescriptor)
        .setParameters(parameters)
        .addStatements(statement)
        .setJsDocDescription(jsDocDescription)
        .setSourcePosition(sourcePosition)
        .build();
  }

  public static List<Variable> createParameterVariables(
      List<ParameterDescriptor> parameterDescriptors) {
    List<Variable> parameters = new ArrayList<>();
    for (ParameterDescriptor parameterDescriptor : parameterDescriptors) {
      parameters.add(
          Variable.builder()
              .setName(parameterDescriptor.getName())
              .setTypeDescriptor(parameterDescriptor.getTypeDescriptor())
              .setParameter(true)
              .build());
    }
    return parameters;
  }

  public static Statement createForwardingStatement(
      SourcePosition sourcePosition,
      Expression qualifier,
      MethodDescriptor toMethodDescriptor,
      boolean isStaticDispatch,
      List<Expression> arguments,
      TypeDescriptor returnTypeDescriptor) {
    // TODO(rluble): Casts are probably needed on arguments if the types differ between the
    // targetMethodDescriptor and its declarationMethodDescriptor.
    Expression forwardingMethodCall =
        MethodCall.builderFrom(toMethodDescriptor)
            .setQualifier(qualifier)
            .setArguments(maybePackageVarargs(toMethodDescriptor, arguments))
            .setStaticDispatch(isStaticDispatch)
            .setSourcePosition(sourcePosition)
            .build();

    return createReturnOrExpressionStatement(
        sourcePosition, forwardingMethodCall, returnTypeDescriptor);
  }

  /** Returns {@code true} if the expression result is used by the parent. */
  public static boolean isExpressionResultUsed(Expression expression, Object parent) {
    return switch (parent) {
      case ExpressionStatement expressionStatement -> false;
      case TryStatement tryStatement -> false;
      case MultiExpression multiExpression ->
          expression == Iterables.getLast(multiExpression.getExpressions());
      case ForStatement forStatement -> expression == forStatement.getConditionExpression();
      case BinaryExpression binaryExpression ->
          // The value of the lhs of an assignment is overwritten and not used.
          !binaryExpression.isSimpleAssignment()
              || expression == binaryExpression.getRightOperand();
      default -> true;
    };
  }

  /**
   * Returns true if {@code expression} is left operand of simple or compound assignment expression.
   */
  public static boolean isAssignmentTarget(Expression expression, Object parent) {
    return switch (parent) {
      case BinaryExpression parentBinaryExpression ->
          parentBinaryExpression.isSimpleOrCompoundAssignment()
              && expression == parentBinaryExpression.getLeftOperand();
      case UnaryExpression unaryExpression ->
          unaryExpression.isSimpleOrCompoundAssignment()
              && expression == unaryExpression.getOperand();
      default -> false;
    };
  }

  /**
   * See JLS 5.2.
   *
   * <p>Note that compound assignments are excluded here. The assignment context arising from
   * compound assignments requires the expression to be rewritten into a plain assignment.
   */
  public static boolean matchesAssignmentContext(BinaryExpression expression) {
    return expression.isSimpleAssignment();
  }

  /** See JLS 5.4. */
  public static boolean matchesStringContext(BinaryExpression binaryExpression) {
    BinaryOperator operator = binaryExpression.getOperator();
    return (operator == BinaryOperator.PLUS_ASSIGN || operator == BinaryOperator.PLUS)
        && TypeDescriptors.isJavaLangString(binaryExpression.getTypeDescriptor());
  }

  /** See JLS 5.6.1. */
  public static boolean matchesUnaryNumericPromotionContext(PrefixExpression prefixExpression) {
    PrefixOperator operator = prefixExpression.getOperator();
    return TypeDescriptors.isBoxedOrPrimitiveType(prefixExpression.getTypeDescriptor())
        && (operator == PrefixOperator.PLUS
            || operator == PrefixOperator.MINUS
            || operator == PrefixOperator.COMPLEMENT);
  }

  /** See JLS 5.6.1. */
  public static boolean matchesUnaryNumericPromotionContext(PostfixExpression postfixExpression) {
    // There are no postfix expressions that match a unary numeric promotion context.
    return false;
  }

  /** See JLS 5.6.2. */
  public static boolean matchesBinaryNumericPromotionContext(BinaryExpression binaryExpression) {
    // Both operands must be boxed or primitive.
    Expression leftOperand = binaryExpression.getLeftOperand();
    Expression rightOperand = binaryExpression.getRightOperand();
    BinaryOperator operator = binaryExpression.getOperator();

    if (!TypeDescriptors.isBoxedOrPrimitiveType(leftOperand.getTypeDescriptor())
        || !TypeDescriptors.isBoxedOrPrimitiveType(rightOperand.getTypeDescriptor())) {
      return false;
    }

    boolean leftIsPrimitive = leftOperand.getTypeDescriptor().isPrimitive();
    boolean rightIsPrimitive = rightOperand.getTypeDescriptor().isPrimitive();

    BinaryOperator binaryOperator =
        operator.isCompoundAssignment() ? operator.getUnderlyingBinaryOperator() : operator;

    return switch (binaryOperator) {
      case TIMES,
          DIVIDE,
          REMAINDER,
          PLUS,
          MINUS,
          LESS,
          GREATER,
          LESS_EQUALS,
          GREATER_EQUALS,
          BIT_XOR,
          BIT_AND,
          BIT_OR ->
          true; // Both numerics and booleans get these operators.
      case EQUALS, NOT_EQUALS ->
          leftIsPrimitive || rightIsPrimitive; // Equality is sometimes instance comparison.
      default -> false;
    };
  }

  /** See JLS 5.1. */
  public static boolean matchesBooleanConversionContext(BinaryOperator operator) {
    return switch (operator) {
      case CONDITIONAL_AND, CONDITIONAL_OR -> true; // Booleans get these operators.
      default -> false;
    };
  }

  /** See JLS 5.1. */
  public static boolean matchesBooleanConversionContext(PrefixOperator operator) {
    return operator == PrefixOperator.NOT;
  }

  /** JsEnum comparison context. */
  public static boolean matchesJsEnumBoxingConversionContext(BinaryExpression binaryExpression) {
    BinaryOperator operator = binaryExpression.getOperator();
    Expression leftOperand = binaryExpression.getLeftOperand();
    Expression rightOperand = binaryExpression.getRightOperand();
    // Use the runtime type descriptor to ignore the specialization of type variables to JsEnums
    // to understand whether the (returned) enum was boxed or unboxed.
    TypeDescriptor lhsTypeDescriptor = leftOperand.getRuntimeTypeDescriptor();
    TypeDescriptor rhsTypeDescriptor = rightOperand.getRuntimeTypeDescriptor();

    return operator.isRelationalOperator()
        // Comparisons with null do not require boxing since null is the same boxed or unboxed.
        && !(leftOperand instanceof NullLiteral)
        && !(rightOperand instanceof NullLiteral)
        // Values of the same JsEnum are compared unboxed. Otherwise the JsEnum operands are boxed,
        // so that values of different JsEnums (which Kotlin allows to compare when they are typed
        // as type variables) are never equal.
        && (isNonNativeJsEnum(lhsTypeDescriptor) || isNonNativeJsEnum(rhsTypeDescriptor))
        && !lhsTypeDescriptor.hasSameRawType(rhsTypeDescriptor);
  }

  /** JsEnum comparison context. */
  public static boolean matchesJsEnumBoxingConversionContext(
      Expression expression, TypeDescriptor testTypeDescriptor) {
    TypeDescriptor expressionTypeDescriptor = expression.getTypeDescriptor();
    return isNonNativeJsEnum(expressionTypeDescriptor)
        && !expressionTypeDescriptor.hasSameRawType(testTypeDescriptor);
  }

  /**
   * Returns the type of the numeric binary expression, which is the wider type of its operands, or
   * int if it is wider.
   *
   * <p>See JLS 5.6.2.
   */
  public static PrimitiveTypeDescriptor getNumericBinaryExpressionTypeDescriptor(
      PrimitiveTypeDescriptor thisTypeDescriptor, PrimitiveTypeDescriptor thatTypeDescriptor) {
    if (TypeDescriptors.isPrimitiveDouble(thisTypeDescriptor)
        || TypeDescriptors.isPrimitiveDouble(thatTypeDescriptor)) {
      return PrimitiveTypes.DOUBLE;
    }

    if (TypeDescriptors.isPrimitiveFloat(thisTypeDescriptor)
        || TypeDescriptors.isPrimitiveFloat(thatTypeDescriptor)) {
      return PrimitiveTypes.FLOAT;
    }

    if (TypeDescriptors.isPrimitiveLong(thisTypeDescriptor)
        || TypeDescriptors.isPrimitiveLong(thatTypeDescriptor)) {
      return PrimitiveTypes.LONG;
    }

    return PrimitiveTypes.INT;
  }

  /**
   * Returns the type of the numeric unary expression, which is the type of its operand, or int if
   * it is wider.
   *
   * <p>See JLS 5.6.1.
   */
  public static PrimitiveTypeDescriptor getNumericUnaryExpressionTypeDescriptor(
      PrimitiveTypeDescriptor thisTypeDescriptor) {
    if (PrimitiveTypes.INT.isWiderThan(thisTypeDescriptor)) {
      return PrimitiveTypes.INT;
    }

    return thisTypeDescriptor;
  }

  /**
   * Returns {@code expression} with the primitive conversion that precedes boxing it to {@code
   * toTypeDescriptor} made explicit, e.g. the constant {@code 65} is converted to {@code char} in
   * {@code Character c = 65;}.
   *
   * <p>Per JLS 5.2, a primitive can only be boxed to a type other than its own boxed type if it is
   * a constant representable in the corresponding {@code Byte}, {@code Short} or {@code Character}
   * type. (The JLS only allows a narrowing conversion here, but javac also accepts conversions that
   * are not narrowing, e.g. {@code Character c = (byte) 65;}.)
   */
  public static Expression maybeConvertBeforeBoxing(
      TypeDescriptor toTypeDescriptor, Expression expression) {
    TypeDescriptor fromTypeDescriptor = expression.getTypeDescriptor();
    if (!fromTypeDescriptor.isPrimitive()
        || !TypeDescriptors.isBoxedType(toTypeDescriptor)
        || fromTypeDescriptor.isSameBaseType(toTypeDescriptor.toUnboxedType())) {
      return expression;
    }
    return CastExpression.builder()
        .setExpression(expression)
        .setCastTypeDescriptor(toTypeDescriptor.toUnboxedType())
        .build();
  }

  /**
   * Returns the function type (JLS 9.9) of the intersection of {@code interfaces}, i.e. the method
   * that a lambda targeting the intersection implements, or {@code null} if the intersection is not
   * a functional interface.
   *
   * <p>The function type of an intersection is not necessarily the single abstract method of its
   * first functional interface: another functional interface might declare the same method with a
   * more specific return type, or implement it with a default method.
   */
  @Nullable
  public static MethodDescriptor getFunctionalMethodDescriptor(
      List<DeclaredTypeDescriptor> interfaces) {
    if (interfaces.isEmpty()) {
      return null;
    }
    if (interfaces.size() == 1) {
      return interfaces.getFirst().getFunctionalMethodDescriptor();
    }

    // Default methods from any of the interfaces, including those that are not functional,
    // implement the abstract methods they override.
    ImmutableList<MethodDescriptor> defaultMethods =
        interfaces.stream()
            .flatMap(i -> i.getPolymorphicMethods().stream())
            .filter(MethodDescriptor::isDefaultMethod)
            .collect(toImmutableList());

    // The single abstract methods that are not implemented by default methods are all
    // override-equivalent in an intersection that is a functional interface (JLS 9.9), and the
    // function type is the one with the most specific return type.
    return interfaces.stream()
        .map(DeclaredTypeDescriptor::getFunctionalMethodDescriptor)
        .filter(Objects::nonNull)
        .filter(m -> !isImplementedByDefaultMethod(m, defaultMethods))
        .reduce((a, b) ->
            a.getReturnTypeDescriptor().isAssignableTo(b.getReturnTypeDescriptor()) ? a : b)
        .orElse(null);
  }

  private static boolean isImplementedByDefaultMethod(
      MethodDescriptor methodDescriptor, List<MethodDescriptor> defaultMethods) {
    // A default method only implements the methods it actually overrides, i.e. not those that a
    // subinterface makes abstract again, e.g. `ReabstractedGet.get()` in
    // `DefaultGet & ReabstractedGet & StringGetter`.
    return defaultMethods.stream()
        .anyMatch(m ->
            m.isOverride(methodDescriptor)
                && m.getEnclosingTypeDescriptor()
                    .isSubtypeOf(methodDescriptor.getEnclosingTypeDescriptor()));
  }

  /**
   * Generates the following code:
   *
   * <p>$Util.$makeLambdaFunction(Type.prototype.m_equal, $instance, Type.$copy);
   */
  public static MethodCall createLambdaInstance(
      DeclaredTypeDescriptor lambdaType, Expression instance) {
    checkArgument(lambdaType.isJsFunctionImplementation());

    // Use the method from the interface instead of the implementation method, since it is the
    // appropriate semantic behaviour. The function might be called (directly as a function) from
    // as a @JsFunction which might require dispatch through the bridge.
    MethodDescriptor jsFunctionMethodDescriptor = lambdaType.getJsFunctionMethodDescriptor();

    // Class.prototype.apply
    String functionalMethodMangledName = jsFunctionMethodDescriptor.getMangledName();

    FieldAccess applyFunctionFieldAccess =
        FieldAccess.builderFrom(
                FieldDescriptor.builder()
                    .setEnclosingTypeDescriptor(lambdaType)
                    .setName(functionalMethodMangledName)
                    .setTypeDescriptor(TypeDescriptors.get().nativeFunction)
                    .setOriginalJsInfo(JsInfo.RAW_FIELD)
                    .build())
            .setQualifier(
                new JsConstructorReference(lambdaType.getTypeDeclaration())
                    .getPrototypeFieldAccess())
            .build();

    FieldAccess copyFunctionFieldAccess =
        FieldAccess.builderFrom(
                FieldDescriptor.builder()
                    .setEnclosingTypeDescriptor(lambdaType)
                    .setName("$copy")
                    .setTypeDescriptor(TypeDescriptors.get().nativeFunction)
                    .setOriginalJsInfo(JsInfo.RAW_FIELD)
                    .build())
            .setQualifier(new JsConstructorReference(lambdaType.getTypeDeclaration()))
            .build();

    return RuntimeMethods.createUtilMethodCall(
        "$makeLambdaFunction", applyFunctionFieldAccess, instance, copyFunctionFieldAccess);
  }

  /** Returns a field declaration statement. */
  public static Statement declarationStatement(Field field, SourcePosition sourcePosition) {
    FieldDescriptor fieldDescriptor = field.getDescriptor();

    Expression declarationExpression =
        FieldAccess.builder()
            .setTarget(fieldDescriptor)
            .setDefaultInstanceQualifier()
            .setSourcePosition(field.getSourcePosition())
            .build();

    if (field.getInitializer() != null) {
      declarationExpression = declarationExpression.infixAssign(field.getInitializer());
    }

    return FieldDeclarationStatement.builder()
        .setExpression(declarationExpression)
        .setFieldDescriptor(fieldDescriptor)
        .setSourcePosition(
            field.isCompileTimeConstant() ? field.getSourcePosition() : sourcePosition)
        .build();
  }

  public static String getSimpleSourceName(List<String> classComponents) {
    String simpleName = Iterables.getLast(classComponents);
    // Prefix anonymous numbered classes with a string to to make their names less odd.
    return startsWithNumber(simpleName) ? "$" + simpleName : simpleName;
  }

  private static boolean startsWithNumber(String string) {
    return !string.isEmpty() && Character.isDigit(string.charAt(0));
  }

  /** Clones a list of expressions */
  @SuppressWarnings("unchecked")
  public static <T extends Cloneable<?>> ImmutableList<T> clone(List<T> nodes) {
    return nodes.stream().map(node -> (T) node.clone()).collect(toImmutableList());
  }

  /** Clones a cloneable or returns null */
  @SuppressWarnings("unchecked")
  public static <T extends Cloneable<?>> T clone(T node) {
    return node != null ? (T) node.clone() : null;
  }

  /**
   * Replaces references to {@code fromDeclarations} by references to {@code toDeclarations} in
   * {@code nodes}.
   */
  public static <T extends Node> List<T> replaceDeclarations(
      List<? extends NameDeclaration> fromDeclarations,
      List<? extends NameDeclaration> toDeclarations,
      List<T> nodes) {
    List<T> result = new ArrayList<>();
    for (T node : nodes) {
      result.add(replaceDeclarations(fromDeclarations, toDeclarations, node));
    }
    return result;
  }

  /**
   * Replaces references to {@code fromDeclarations} by references to {@code toDeclarations} in
   * {@code node}.
   */
  @SuppressWarnings("unchecked")
  public static <T extends Node> T replaceDeclarations(
      List<? extends NameDeclaration> fromDeclarations,
      List<? extends NameDeclaration> toDeclarations,
      T node) {
    checkArgument(fromDeclarations.size() == toDeclarations.size());

    Map<NameDeclaration, NameDeclaration> toDeclarationByFromDeclaration = new HashMap<>();
    for (int i = 0; i < fromDeclarations.size(); i++) {
      toDeclarationByFromDeclaration.put(fromDeclarations.get(i), toDeclarations.get(i));
    }

    return (T)
        node.acceptInternal(
            // The declarations can also be referenced from nested types, e.g. captured variables.
            new AbstractRewriter(NestedTypeTraversal.VISIT) {
              @Override
              public NameDeclaration rewriteNameDeclaration(NameDeclaration nameDeclaration) {
                NameDeclaration toNameDeclaration =
                    toDeclarationByFromDeclaration.get(nameDeclaration);
                return toNameDeclaration == null ? nameDeclaration : toNameDeclaration;
              }

              @Override
              public LabelReference rewriteLabelReference(LabelReference labelReference) {
                return (LabelReference) replaceReference(labelReference);
              }

              @Override
              public VariableReference rewriteVariableReference(
                  VariableReference variableReference) {
                return (VariableReference) replaceReference(variableReference);
              }

              private Reference<?> replaceReference(Reference<?> reference) {
                NameDeclaration nameDeclaration =
                    toDeclarationByFromDeclaration.get(reference.getTarget());
                if (nameDeclaration != null) {
                  return nameDeclaration.createReference();
                }
                return reference;
              }
            });
  }

  /** Get a list of references for {@code variables}. */
  public static ImmutableList<Expression> getReferences(List<Variable> variables) {
    return variables.stream().map(Variable::createReference).collect(toImmutableList());
  }

  /** Creates an implicit constructor that forwards to a specific super constructor. */
  public static Method createImplicitAnonymousClassConstructor(
      SourcePosition sourcePosition,
      MethodDescriptor constructorDescriptor,
      MethodDescriptor superConstructorDescriptor,
      Expression superCallQualifier) {

    List<Variable> constructorParameters = new ArrayList<>();
    int index = 0;
    for (TypeDescriptor parameterTypeDescriptor :
        constructorDescriptor.getParameterTypeDescriptors()) {
      String parameterName = "$_" + index;
      constructorParameters.add(
          Variable.builder()
              .setName(parameterName)
              .setTypeDescriptor(parameterTypeDescriptor)
              .setParameter(true)
              .build());
      index++;
    }

    ImmutableList<Expression> superConstructorArguments =
        constructorParameters.stream().map(Variable::createReference).collect(toImmutableList());

    return Method.builder()
        .setMethodDescriptor(constructorDescriptor)
        .setParameters(constructorParameters)
        .addStatements(
            MethodCall.builderFrom(superConstructorDescriptor)
                .setQualifier(superCallQualifier)
                .setArguments(superConstructorArguments)
                .build()
                .makeStatement(sourcePosition))
        .setSourcePosition(sourcePosition)
        .build();
  }

  public static Expression removeUncheckedTypeConversions(Expression expression) {
    if (expression instanceof JsDocCastExpression jsDocCastExpression) {
      return removeUncheckedTypeConversions(jsDocCastExpression.getExpression());
    } else if (expression instanceof CastExpression castExpression
        && castExpression.isUnchecked()) {
      return removeUncheckedTypeConversions(castExpression.getExpression());
    }
    return expression;
  }

  /**
   * Create a return statement if the return type is not void; otherwise create an expression
   * statement
   */
  public static Statement createReturnOrExpressionStatement(
      SourcePosition sourcePosition,
      Expression expression,
      TypeDescriptor methodReturnTypeDescriptor) {
    if (TypeDescriptors.isPrimitiveVoid(methodReturnTypeDescriptor)) {
      return expression.makeStatement(sourcePosition);
    }

    // We may hit a Kotlin rough edge where Kotlin needs Unit to be returned, but expression has a
    // void type. In which case we can just use a multi-expression: (expression, Unit.INSTANCE)
    if (TypeDescriptors.isPrimitiveVoid(expression.getTypeDescriptor())
        && TypeDescriptors.isKotlinUnit(methodReturnTypeDescriptor)) {
      expression =
          MultiExpression.builder()
              .addExpressions(expression, RuntimeMethods.getKotlinUnitInstance())
              .build();
    }

    return ReturnStatement.builder()
        .setExpression(expression)
        .setSourcePosition(sourcePosition)
        .build();
  }

  /**
   * Returns a TypeDescriptor to refer to the enclosing name that represents the member namespace;
   * this will transform a namespace=a.b.c on an JsMethod into a fictitious TypeDescriptor for
   * namespace=a.b and name=c.
   */
  public static DeclaredTypeDescriptor getNamespaceAsTypeDescriptor(
      MemberDescriptor memberDescriptor) {
    String memberJsNamespace = memberDescriptor.getJsNamespace();
    if (JsUtils.isGlobal(memberJsNamespace)) {
      return TypeDescriptors.get().globalNamespace;
    }

    List<String> components = Splitter.on('.').omitEmptyStrings().splitToList(memberJsNamespace);

    String jsNamespace = buildQualifiedName(components.subList(0, components.size() - 1).stream());
    String jsName = Iterables.getLast(components);
    return TypeDescriptors.createNativeTypeDescriptor(jsNamespace, jsName);
  }

  /** Returns a qualified name, ignoring empty and {@code null} {@code parts}. */
  public static String buildQualifiedName(String... parts) {
    return buildQualifiedName(Arrays.stream(parts));
  }

  /** Returns a qualified name, ignoring empty and {@code null} {@code parts}. */
  public static String buildQualifiedName(Stream<String> parts) {
    return parts.filter(notNull()).filter(not(String::isEmpty)).collect(Collectors.joining("."));
  }

  /**
   * Creates a static method in {@code targetTypeDescriptor} with the same signature and body as
   * {@code method}.
   */
  public static Method createStaticOverlayMethod(
      Method method, TypeDeclaration overlayTypeDeclaration) {
    return method.toBuilder()
        .setMethodDescriptor(
            createStaticOverlayMethodDescriptor(method.getDescriptor(), overlayTypeDeclaration))
        .build();
  }

  /**
   * Creates a static MethodDescriptor in {@code targetTypeDescriptor} with the same signature as
   * {@code methodDescriptor}.
   */
  public static MethodDescriptor createStaticOverlayMethodDescriptor(
      MethodDescriptor methodDescriptor, TypeDeclaration overlayTypeDeclaration) {
    checkArgument(methodDescriptor.isStatic());

    return methodDescriptor.transform(builder ->
        builder
            .setOriginalJsInfo(JsInfo.NONE)
            .setEnclosingTypeDescriptor(overlayTypeDeclaration.toDescriptor())
            .removeParameterOptionality());
  }

  /**
   * Devirtualizes {@code Method} by making {@code this} into an explicit argument and placing the
   * resulting method in {@code enclosingTypeDescriptor}.
   */
  public static Method devirtualizeMethod(
      Method method, DeclaredTypeDescriptor enclosingTypeDescriptor) {
    return devirtualizeMethod(method, enclosingTypeDescriptor, null);
  }

  /**
   * Devirtualizes {@code Method} by making {@code this} into an explicit argument and placing the
   * resulting method in {@code enclosingTypeDescriptor} and adding {@code postfix} to its name to
   * avoid possible name collisions with already existing static methods.
   */
  public static Method devirtualizeMethod(Method method, String postfix) {
    checkArgument(!postfix.isEmpty());
    return devirtualizeMethod(method, method.getDescriptor().getEnclosingTypeDescriptor(), postfix);
  }

  /**
   * Devirtualizes {@code Method} by making {@code this} into an explicit argument and placing the
   * resulting method in according to {@code devirtualizedMethodDescriptor}.
   */
  public static Method devirtualizeMethod(
      Method method, DeclaredTypeDescriptor enclosingTypeDescriptor, String postfix) {
    checkArgument(method.getDescriptor().isInstanceMember());
    checkArgument(!method.getDescriptor().isInitMethod(), "Do not devirtualize init().");

    MethodDescriptor devirtualizedMethodDescriptor =
        devirtualizeMethodDescriptor(
            method.getDescriptor(), enclosingTypeDescriptor, Optional.ofNullable(postfix));

    final Variable thisArg =
        Variable.builder()
            .setName("$thisArg")
            .setTypeDescriptor(method.getDescriptor().getEnclosingTypeDescriptor().toNonNullable())
            .setParameter(true)
            .setFinal(true)
            .build();

    // Replace all 'this' and 'super' references in the method with a reference to the newly
    // introduced parameter.
    method.accept(
        new AbstractRewriter() {
          @Override
          public Node rewriteThisReference(ThisReference thisReference) {
            return thisArg.createReference();
          }

          @Override
          public Node rewriteSuperReference(SuperReference superReference) {
            return thisArg.createReference();
          }
        });

    // Add the static method to current type.
    return Method.builder()
        .setMethodDescriptor(devirtualizedMethodDescriptor)
        .setParameters(
            ImmutableList.<Variable>builder().add(thisArg).addAll(method.getParameters()).build())
        .addStatements(method.getBody().getStatements())
        .setSourcePosition(method.getSourcePosition())
        .build();
  }

  /**
   * Creates devirtualized method call of {@code methodCall} as method call to the static method in
   * {@code targetTypeDescriptor} with the {@code instanceTypeDescriptor} as the first parameter
   * type.
   *
   * <p>instance.instanceMethod(a, b) => TargetType.staticMethod(instance, a, b)
   */
  public static MethodCall devirtualizeMethodCall(
      MethodCall methodCall, DeclaredTypeDescriptor targetTypeDescriptor) {
    return devirtualizeMethodCall(methodCall, targetTypeDescriptor, null);
  }

  /**
   * Creates devirtualized method call of {@code methodCall} as method call to the corresponding
   * static method in the same type with the {@code instanceTypeDescriptor} as the first parameter
   * type. Since the devirtualized method is in the same type a {@code postfix} is used to make sure
   * there is no collision with an already existing static method.
   *
   * <p>instance.instanceMethod(a, b) => staticMethod_postfix(instance, a, b)
   */
  public static MethodCall devirtualizeMethodCall(MethodCall methodCall, String postfix) {
    checkArgument(!postfix.isEmpty());
    return devirtualizeMethodCall(
        methodCall, methodCall.getTarget().getEnclosingTypeDescriptor(), postfix);
  }

  public static MethodCall devirtualizeMethodCall(
      MethodCall methodCall, DeclaredTypeDescriptor targetTypeDescriptor, String postfix) {
    MethodDescriptor devirtualizedMethodDescriptor =
        devirtualizeMethodDescriptor(
            methodCall.getTarget(), targetTypeDescriptor, Optional.ofNullable(postfix));

    Expression qualifier = checkNotNull(methodCall.getQualifier());
    if (qualifier instanceof SuperReference superReference) {
      // A 'super' qualifier is used to resolve to the correct method to dispatch, once the method
      // is devirutalized and receives the qualifier as its first parameter, 'super' must be turned
      // into 'this' since both evaluate to the implicit instance parameter but 'super' is not
      // valid as a general expression.
      qualifier = new ThisReference(superReference.getTypeDescriptor());
    }
    // Call the method like Objects.foo(instance, ...)
    ImmutableList<Expression> arguments =
        ImmutableList.<Expression>builder()
            // Turn the instance into the first parameter to the devirtualized method.
            .add(qualifier)
            .addAll(methodCall.getArguments())
            .build();
    return MethodCall.builderFrom(devirtualizedMethodDescriptor).setArguments(arguments).build();
  }

  /**
   * Creates a devirtualized static MethodDescriptor from an instance MethodDescriptor.
   *
   * <p>The static MethodDescriptor has an extra parameter as its first parameter whose type is the
   * enclosing class of {@code methodDescriptor}.
   */
  private static MethodDescriptor devirtualizeMethodDescriptor(
      MethodDescriptor methodDescriptor,
      DeclaredTypeDescriptor targetTypeDescriptor,
      Optional<String> postfix) {

    DeclaredTypeDescriptor enclosingTypeDescriptor = methodDescriptor.getEnclosingTypeDescriptor();

    String devirtualizedMethodName = methodDescriptor.getName() + postfix.orElse("");
    return methodDescriptor.transform(builder ->
        builder
            .setName(devirtualizedMethodName)
            .setEnclosingTypeDescriptor(targetTypeDescriptor)
            // The instance ($thisArg) parameter is assumed non nullable for
            // the typing perspective.
            .addParameterDescriptors(
                0,
                ParameterDescriptor.create(
                    "$thisArg", enclosingTypeDescriptor.getDeclarationDescriptor().toNonNullable()))
            .addTypeParameterTypeDescriptors(
                0, enclosingTypeDescriptor.getTypeDeclaration().getTypeParameterDescriptors())
            .addTypeArgumentTypeDescriptors(0, enclosingTypeDescriptor.getTypeArgumentDescriptors())
            .setStatic(true)
            .setOrigin(
                methodDescriptor.isSynthetic()
                    ? methodDescriptor.getOrigin()
                    : MethodOrigin.SYNTHETIC_METHOD)
            .setConstructor(false)
            .setAbstract(false)
            .setDefaultMethod(false)
            .setOriginalJsInfo(JsInfo.NONE)
            .removeParameterOptionality());
  }

  /** Returns an Optional.empty() if optionalSourcePosition is empty or unnamed */
  public static SourcePosition removeUnnamedSourcePosition(SourcePosition sourcePosition) {
    return sourcePosition.getName() == null ? SourcePosition.NONE : sourcePosition;
  }

  /** Returns the arguments with the vararg arguments packaged together as an array if necessary. */
  public static List<Expression> maybePackageVarargs(
      MethodDescriptor methodDescriptor, List<Expression> arguments) {
    if (!shouldPackageVarargs(methodDescriptor, arguments)) {
      return arguments;
    }

    int parameterLength = methodDescriptor.getParameterDescriptors().size();
    Expression packagedVarargs = getPackagedVarargs(methodDescriptor, arguments);
    List<Expression> result = new ArrayList<>(arguments.subList(0, parameterLength - 1));
    result.add(packagedVarargs);
    return result;
  }

  /** Returns if a method call is invoked with varargs that are not in an explicit array format. */
  private static boolean shouldPackageVarargs(
      MethodDescriptor methodDescriptor, List<Expression> arguments) {
    int parametersLength = methodDescriptor.getParameterDescriptors().size();
    if (!methodDescriptor.isVarargs()) {
      return false;
    }
    if (arguments.size() != parametersLength) {
      return true;
    }
    Expression lastArgument = arguments.get(parametersLength - 1);
    ParameterDescriptor lastParameter =
        methodDescriptor.getParameterDescriptors().get(parametersLength - 1);

    return !(lastArgument instanceof NullLiteral)
        && !lastArgument.getTypeDescriptor().isAssignableTo(lastParameter.getTypeDescriptor());
  }

  /** Returns the package the varargs argument as an array. */
  private static Expression getPackagedVarargs(
      MethodDescriptor methodDescriptor, List<Expression> arguments) {
    checkArgument(methodDescriptor.isVarargs());
    int varargsParameterIndex = methodDescriptor.getParameterDescriptors().size() - 1;
    TypeDescriptor varargsTypeDescriptor =
        methodDescriptor.getParameterTypeDescriptors().get(varargsParameterIndex);
    return ArrayLiteral.builder()
        .setTypeDescriptor((ArrayTypeDescriptor) varargsTypeDescriptor)
        .setValueExpressions(arguments.subList(varargsParameterIndex, arguments.size()))
        .build();
  }

  /** Returns whether the parameter is annotated with {@code @DoNotAutobox}. */
  public static boolean isAnnotatedWithDoNotAutobox(
      MethodDescriptor.ParameterDescriptor parameter) {
    return parameter.hasAnnotation("javaemul.internal.annotations.DoNotAutobox");
  }

  /** Whether the function is the identity function. */
  public static boolean isIdentityFunction(Function<?, ?> function) {
    return function == Function.identity();
  }

  /** Creates a synthetic property setter descriptor for the specified field. */
  public static MethodDescriptor getSetterMethodDescriptor(FieldDescriptor fieldDescriptor) {
    return createMethodDescriptorBuilderFrom(fieldDescriptor)
        .setOrigin(MethodDescriptor.MethodOrigin.SYNTHETIC_PROPERTY_SETTER)
        .setParameterDescriptors(
            ParameterDescriptor.create("value", fieldDescriptor.getTypeDescriptor()))
        .setReturnTypeDescriptor(PrimitiveTypes.VOID)
        .setOriginalJsInfo(
            fieldDescriptor.isJsProperty()
                ? fieldDescriptor.getJsInfo().toBuilder()
                    .setJsMemberType(JsMemberType.SETTER)
                    .setJsName(fieldDescriptor.getSimpleJsName())
                    .build()
                : JsInfo.NONE)
        .setDeclarationDescriptor(
            fieldDescriptor.isDeclaration()
                ? null
                : getSetterMethodDescriptor(fieldDescriptor.getDeclarationDescriptor()))
        .build();
  }

  /** Creates a synthetic property getter descriptor for the specified field. */
  public static MethodDescriptor getGetterMethodDescriptor(FieldDescriptor fieldDescriptor) {
    return createMethodDescriptorBuilderFrom(fieldDescriptor)
        .setOrigin(MethodDescriptor.MethodOrigin.SYNTHETIC_PROPERTY_GETTER)
        .setReturnTypeDescriptor(fieldDescriptor.getTypeDescriptor())
        .setOriginalJsInfo(
            fieldDescriptor.isJsProperty()
                ? fieldDescriptor.getJsInfo().toBuilder()
                    .setJsMemberType(JsMemberType.GETTER)
                    .setJsName(fieldDescriptor.getSimpleJsName())
                    .build()
                : JsInfo.NONE)
        // A getter of a field accessed through a parameterized type, e.g. `T value` read as
        // `holder.value` with `Holder<String>`, is a specialization of the getter of the declared
        // field, so that it refers to the same method as the one synthesized for the declaration.
        .setDeclarationDescriptor(
            fieldDescriptor.isDeclaration()
                ? null
                : getGetterMethodDescriptor(fieldDescriptor.getDeclarationDescriptor()))
        .build();
  }

  /** Returns the type of the iterable element for a type might appear in a foreach statement. */
  public static TypeDescriptor getIterableElement(TypeDescriptor typeDescriptor) {
    if (typeDescriptor.isArray()) {
      return ((ArrayTypeDescriptor) typeDescriptor).getComponentTypeDescriptor();
    }

    TypeDescriptor iteratorTypeDescriptor =
        typeDescriptor.getMethodDescriptor("iterator").getReturnTypeDescriptor();

    return iteratorTypeDescriptor.getMethodDescriptor("next").getReturnTypeDescriptor();
  }

  private static MethodDescriptor.Builder createMethodDescriptorBuilderFrom(
      FieldDescriptor fieldDescriptor) {
    return MethodDescriptor.builder()
        .setEnclosingTypeDescriptor(fieldDescriptor.getEnclosingTypeDescriptor())
        .setName(fieldDescriptor.getName())
        .setVisibility(fieldDescriptor.getVisibility())
        .setStatic(fieldDescriptor.isStatic())
        // TODO(b/402181063): Determine if we need to propagate annotations here.
        .setAnnotations(
            fieldDescriptor.getAnnotations().stream()
                .filter(AstUtils::isDeprecatedAnnotation)
                .collect(toImmutableList()))
        .setNative(fieldDescriptor.isNative());
  }

  private static boolean isDeprecatedAnnotation(Annotation annotation) {
    return annotation.getTypeDescriptor().getQualifiedSourceName().equals("java.lang.Deprecated")
        || annotation.getTypeDescriptor().getQualifiedSourceName().equals("kotlin.Deprecated");
  }

  /** Returns the field descriptor for the const field that holds the ordinal value. */
  public static FieldDescriptor getEnumOrdinalConstantFieldDescriptor(
      FieldDescriptor fieldDescriptor) {
    checkArgument(fieldDescriptor.isStatic());
    return fieldDescriptor.toBuilder()
        .setName("$ordinal_" + fieldDescriptor.getName())
        .setEnumConstant(false)
        .setCompileTimeConstant(true)
        .setConstantValue(fieldDescriptor.getEnumOrdinalValue())
        .setTypeDescriptor(PrimitiveTypes.INT)
        .setOriginalJsInfo(JsInfo.NONE)
        .setOrigin(FieldOrigin.SYNTHETIC_ORDINAL_FIELD)
        .build();
  }

  /** Returns the value field descriptor for a JsEnum */
  @Nullable
  private static FieldDescriptor getJsEnumValueFieldDescriptor(TypeDeclaration typeDeclaration) {
    checkState(typeDeclaration.isJsEnum());
    return typeDeclaration.getDeclaredFieldDescriptors().stream()
        .filter(AstUtils::isJsEnumCustomValueField)
        .findFirst()
        .orElse(null);
  }

  public static boolean isJsEnumCustomValueField(MemberDescriptor memberDescriptor) {
    return memberDescriptor.isField()
        && memberDescriptor.getName().equals("value")
        && memberDescriptor.getEnclosingTypeDescriptor().isJsEnum();
  }

  public static boolean isPrimitiveNonNativeJsEnum(TypeDescriptor typeDescriptor) {
    return typeDescriptor.isJsEnum() && getJsEnumValueFieldType(typeDescriptor).isPrimitive();
  }

  public static TypeDescriptor getJsEnumValueFieldType(TypeDescriptor typeDescriptor) {
    checkState(typeDescriptor.isJsEnum());
    return getJsEnumValueFieldType(
        ((DeclaredTypeDescriptor) typeDescriptor.toRawTypeDescriptor()).getTypeDeclaration());
  }

  /** Returns the value field for a JsEnum. */
  public static TypeDescriptor getJsEnumValueFieldType(TypeDeclaration typeDeclaration) {
    FieldDescriptor valueFieldDescriptor = getJsEnumValueFieldDescriptor(typeDeclaration);
    // This method should be used carefully. A properly declared JsEnum will always have
    // a value field if it has a custom value (after validation); but due to header compilation
    // removing private fields, the field might not be visible across compilation boundaries and
    // and this method could give incorrect information in that case.
    checkState(valueFieldDescriptor != null || !typeDeclaration.getJsEnumInfo().hasCustomValue());
    return valueFieldDescriptor == null
        ? PrimitiveTypes.INT
        : valueFieldDescriptor.getTypeDescriptor();
  }

  /** Returns the type to use for instanceof checking for a native JsEnum. */
  public static DeclaredTypeDescriptor getJsEnumValueFieldInstanceCheckType(
      TypeDeclaration typeDeclaration) {
    TypeDescriptor valueTypeDescriptor =
        getJsEnumValueFieldDescriptor(typeDeclaration).getTypeDescriptor();
    // The JavaScript types are either number, boolean or string. As a shortcut we use the
    // instanceof checks for Double, Boolean and String respectively, instead of duplicating the
    // code.
    // Note that this is not equivalent to use .toBoxedType since for example [int].toBoxedType()
    // will actually be java.lang.Integer not the runtime type for an unboxed number enum.
    if (TypeDescriptors.isNumericPrimitive(valueTypeDescriptor)) {
      return TypeDescriptors.get().javaLangDouble;
    } else if (TypeDescriptors.isPrimitiveBoolean(valueTypeDescriptor)) {
      return TypeDescriptors.get().javaLangBoolean;
    } else {
      return (DeclaredTypeDescriptor) valueTypeDescriptor;
    }
  }

  /** Return the static field that will hold the value for a system property. */
  public static MethodDescriptor getSystemGetPropertyGetter(
      String systemPropertyString, boolean requiredProperty) {
    return MethodDescriptor.builder()
        .setEnclosingTypeDescriptor(getSystemPropertyHolder().toDescriptor())
        // TODO(rluble): Sanitize the system property string.
        .setName(systemPropertyString)
        .setReturnTypeDescriptor(TypeDescriptors.get().javaLangString)
        .setOrigin(
            requiredProperty
                ? MethodOrigin.SYNTHETIC_SYSTEM_PROPERTY_GETTER_REQUIRED
                : MethodOrigin.SYNTHETIC_SYSTEM_PROPERTY_GETTER_OPTIONAL)
        .setStatic(true)
        .setVisibility(Visibility.PRIVATE)
        .build();
  }

  /** Return the type descriptor for the holder of system properties. */
  public static TypeDeclaration getSystemPropertyHolder() {
    return TypeDeclaration.builder()
        .setQualifiedSourceName("javaemul.internal.SystemPropertyPool")
        .setKind(Kind.INTERFACE)
        .build();
  }

  /** Returns true if {@code methodCall} is a call to {@link System#getProperty}. */
  public static boolean isSystemGetPropertyCall(MethodCall methodCall) {
    return "java.lang.System.getProperty".equals(methodCall.getTarget().getQualifiedBinaryName());
  }

  /**
   * Returns true if {@code typeDescriptor} is a non native JsEnum, i.e. a JsEnum that requires
   * boxing.
   */
  public static boolean isNonNativeJsEnum(TypeDescriptor typeDescriptor) {
    return typeDescriptor.isJsEnum() && !typeDescriptor.isNative();
  }

  /** Returns true if {@code typeDescriptor} is a native JsEnum. */
  public static boolean isNativeJsEnum(TypeDescriptor typeDescriptor) {
    return typeDescriptor.isJsEnum() && typeDescriptor.isNative();
  }

  /** Returns true {@code typeDescriptor} requires bridges be generated for boxing/unboxing. */
  public static boolean isBoxableJsEnumType(TypeDescriptor typeDescriptor) {
    return isJsEnumBoxingSupported() && isNonNativeJsEnum(typeDescriptor);
  }

  /**
   * Returns true if {@code typeDescriptor} is a boxable JsEnum that specializes {@code
   * declarationTypeDescriptor}, which is not one, e.g. {@code MyJsEnum} specializing {@code T} in
   * {@code <T> void m(T t)}. Values are boxed in the declaration but not in the specialization.
   */
  public static boolean isSpecializedToBoxableJsEnum(
      TypeDescriptor declarationTypeDescriptor, TypeDescriptor typeDescriptor) {
    return isBoxableJsEnumType(typeDescriptor) && !isBoxableJsEnumType(declarationTypeDescriptor);
  }

  /** Returns true if JsEnums undergo boxing/unboxing in this backend in general. */
  public static boolean isJsEnumBoxingSupported() {
    // Check if the JsEnum boxed type exists for the current backend. Not all backends utilize
    // JsEnum semantics.
    return TypeDescriptors.get().javaemulInternalBoxedLightEnum != null;
  }

  /** Returns true if {@code typeDescriptor} is a non native JsEnum array. */
  public static boolean isNonNativeJsEnumArray(TypeDescriptor typeDescriptor) {
    return typeDescriptor.isArray()
        && isNonNativeJsEnum(((ArrayTypeDescriptor) typeDescriptor).getLeafTypeDescriptor());
  }

  /**
   * Returns true if a cast from {@code fromTypeDescriptor} to {@code toTypeDescriptor} that does
   * not need a runtime type check is safe to be marked as unchecked.
   *
   * <p>A cast cannot be unchecked if it needs to perform a type conversion (e.g. primitive
   * conversions, boxing/unboxing, or JsEnum boxing/unboxing).
   */
  public static boolean canBeUncheckedCast(
      TypeDescriptor fromTypeDescriptor, TypeDescriptor toTypeDescriptor) {
    return !fromTypeDescriptor.isPrimitive()
        && !toTypeDescriptor.isPrimitive()
        && !isNonNativeJsEnum(fromTypeDescriptor)
        && !isNonNativeJsEnum(toTypeDescriptor);
  }

  /** Gets the initial value for a field or variable for the be assigned to a Wasm variable. */
  public static Expression getInitialValue(TypeDescriptor typeDescriptor) {
    return typeDescriptor.getDefaultValue();
  }

  /**
   * Returns {@code true} if the specified array type should be rendered as a native Closure array.
   */
  public static boolean shouldUseUntypedArray(TypeDescriptor typeDescriptor) {
    checkArgument(typeDescriptor.isArray());
    ArrayTypeDescriptor arrayTypeDescriptor = (ArrayTypeDescriptor) typeDescriptor;
    return arrayTypeDescriptor.isUntypedArray()
        || arrayTypeDescriptor.getLeafTypeDescriptor().isJsEnum();
  }

  /** Returns a list of null values. */
  public static List<Expression> createListOfNullValues(int size) {
    return Collections.nCopies(size, TypeDescriptors.get().javaLangObject.getNullValue());
  }

  /** Pads the expression list with null literals to the requested {@code size}. */
  public static void addNullPadding(List<Expression> expressionList, int size) {
    while (expressionList.size() < size) {
      expressionList.add(TypeDescriptors.get().javaLangObject.getNullValue());
    }
  }

  /** Sets the implicit qualifier for a member reference if it needs a qualifier. */
  public static MemberReference resolveImplicitQualifier(
      MemberReference memberReference, DeclaredTypeDescriptor contextTypeDescriptor) {
    MemberDescriptor target = memberReference.getTarget();
    DeclaredTypeDescriptor targetQualifierType = getTargetQualifierTypeDescriptor(target);
    if (target.isLocalFunction()
        || memberReference.getQualifier() != null
        || targetQualifierType == null) {
      return memberReference;
    }

    // Normally unqualified instance references would get the implicit instance of the current type
    // as their qualifier, but this() and super() constructor calls can never be qualified by
    // themselves (they happen in the constructor and the implicit instance is the one being
    // constructed). In this case the enclosing instance of the class is the starting point of the
    // search of for the qualifier.
    contextTypeDescriptor =
        memberReference instanceof MethodCall && target.isConstructor()
            ? contextTypeDescriptor.getEnclosingTypeDescriptor()
            : contextTypeDescriptor;

    return memberReference.toBuilder()
        .setQualifier(createImplicitQualifierExpression(contextTypeDescriptor, targetQualifierType))
        .build();
  }

  @Nullable
  private static DeclaredTypeDescriptor getTargetQualifierTypeDescriptor(
      MemberDescriptor memberDescriptor) {
    if (memberDescriptor.isStatic()) {
      return null;
    }

    DeclaredTypeDescriptor typeContainingMember = memberDescriptor.getEnclosingTypeDescriptor();
    if (memberDescriptor.isConstructor()) {
      if (!typeContainingMember.getTypeDeclaration().isCapturingEnclosingInstance()) {
        return null;
      }
      // Return the type that is captured which is the enclosing instance.
      // E.g.
      //  class A {
      //    class B {
      //      B() {}
      //    }
      //  }
      //
      // The enclosing type of the constructor B() is the type B, but the qualifier that is needed
      // for creating instances (a.new B()) is A, the enclosing type of the class B.
      return typeContainingMember.getEnclosingTypeDescriptor();
    }
    return typeContainingMember;
  }

  /**
   * Given a target type (where the field or method is declared) and a context type, finds the
   * closest enclosing type of the context type that is a subclass of the target type and creates a
   * (qualified) this reference.
   */
  private static Expression createImplicitQualifierExpression(
      DeclaredTypeDescriptor contextTypeDescriptor, DeclaredTypeDescriptor targetTypeDescriptor) {
    // The implicit qualifier is the first class from inner to outer context that has
    // a targetTypeDescriptor supertype.
    for (DeclaredTypeDescriptor qualifierTypeDescriptor = contextTypeDescriptor;
        qualifierTypeDescriptor != null;
        qualifierTypeDescriptor = qualifierTypeDescriptor.getEnclosingTypeDescriptor()) {
      if (qualifierTypeDescriptor.isSubtypeOf(targetTypeDescriptor)) {
        // If the reference is to an enclosing type or to an interface type, then mark it as
        // qualified to make it consistent of how a user should write it in the source code.
        boolean isQualified =
            !qualifierTypeDescriptor.hasSameRawType(contextTypeDescriptor)
                || qualifierTypeDescriptor.isInterface();
        return new ThisReference(qualifierTypeDescriptor, isQualified);
      }
    }

    // Ideally this code path should not be reachable, however for the case of JsEnum and optimized
    // @AutoValue/@AutoValue.Builder/@AutoBuilder, the super type information in the type descriptor
    // is inconsistent with the super type in the type object. This is due to the fact that
    // optimizations that alter the class hierarchy are not reflected in the type model.
    TypeDeclaration contextTypeDeclaration = contextTypeDescriptor.getTypeDeclaration();
    if (contextTypeDeclaration.isJsEnum()
        || isAnnotatedWithAutoValue(contextTypeDeclaration)
        || isAnnotatedWithAutoValueBuilder(contextTypeDeclaration)
        || isAnnotatedWithAutoBuilder(contextTypeDeclaration)) {
      return new ThisReference(contextTypeDescriptor);
    }
    // TODO(b/241300930): Remove when anonymous classes defined in inline functions are not marked
    //  as inner classes.
    return NullLiteral.get(targetTypeDescriptor);
  }

  /** Returns true if the specified type is annotated with AutoValue. */
  public static boolean isAnnotatedWithAutoValue(TypeDeclaration type) {
    return type.hasAnnotation("com.google.auto.value.AutoValue")
        || type.hasAnnotation("javaemul.lang.annotations.WasAutoValue");
  }

  /** Returns true if the specified type is annotated with AutoValue.Builder. */
  public static boolean isAnnotatedWithAutoValueBuilder(TypeDeclaration type) {
    return type.hasAnnotation("com.google.auto.value.AutoValue.Builder")
        || type.hasAnnotation("javaemul.lang.annotations.WasAutoValue.Builder");
  }

  /** Returns true if the specified type is annotated with AutoBuilder. */
  public static boolean isAnnotatedWithAutoBuilder(TypeDeclaration type) {
    return type.hasAnnotation("com.google.auto.value.AutoBuilder")
        || type.hasAnnotation("javaemul.lang.annotations.WasAutoBuilder");
  }

  /** Returns true if the specified type is generated by AutoValue or an AutoValue extension. */
  public static boolean isAutoValueGenerated(@Nullable TypeDeclaration type) {
    if (type == null) {
      return false;
    }
    ImmutableList<String> generators = getGeneratedBy(type);
    // AutoValue extensions generate subclasses of AutoValue-generated classes.
    return generators.contains("com.google.auto.value.processor.AutoValueProcessor")
        || (!generators.isEmpty() && isAutoValueGenerated(type.getSuperTypeDeclaration()));
  }

  /** Returns true if the specified type is generated by AutoBuilder. */
  public static boolean isAutoBuilderGenerated(@Nullable TypeDeclaration type) {
    return type != null
        && getGeneratedBy(type).contains("com.google.auto.value.processor.AutoBuilderProcessor");
  }

  /** Returns the generator names in the {@code @Generated} annotation on {@code type}. */
  public static ImmutableList<String> getGeneratedBy(TypeDeclaration type) {
    Annotation generated = type.getAnnotation("javax.annotation.processing.Generated");
    return generated == null ? ImmutableList.of() : generated.getStringArrayValue("value");
  }

  /** Returns a list of statements in {@code body} which may be a block or a single statement. */
  public static List<Statement> getBodyStatements(Statement body) {
    return body instanceof Block block ? block.getStatements() : ImmutableList.of(body);
  }

  public static boolean needsVisibilityBridge(MethodDescriptor methodDescriptor) {
    if (!methodDescriptor.getVisibility().isPublicOrProtected()) {
      return false;
    }

    // If the method overrides a public or protected method in a superclass in the same package, any
    // package-private method in this package is already exposed by a supertype, so this method is
    // not the one exposing it.
    if (methodDescriptor.getJavaOverriddenMethodDescriptors().stream()
        .filter(md -> !md.getEnclosingTypeDescriptor().isInterface())
        .filter(md ->
            md.getEnclosingTypeDescriptor()
                .isInSamePackage(methodDescriptor.getEnclosingTypeDescriptor()))
        .anyMatch(md -> md.getVisibility().isPublicOrProtected())) {
      return false;
    }

    // This method overrides and exposes a package-private method from a superclass. A bridge is
    // needed if the overridden package-private method is mangled (because it is annotated with
    // @J2ktPublic or shadows a package-private method from a different package).
    return methodDescriptor.getJavaOverriddenMethodDescriptors().stream()
        .filter(md -> md.getVisibility().isPackagePrivate())
        .anyMatch(md ->
            md.hasAnnotation("com.google.common.annotations.J2ktPublic")
                || needsPackagePrivateMangling(md));
  }

  /**
   * Returns whether the package-private {@code methodDescriptor} is mangled in Kotlin to avoid
   * clashing with a package-private method with the same signature in a superclass in another
   * package.
   *
   * <p>This is decided at the root of the Java override chain, which is mangled if it shadows any
   * method, and every method in the chain inherits that decision.
   */
  public static boolean needsPackagePrivateMangling(MethodDescriptor methodDescriptor) {
    if (!methodDescriptor.getVisibility().isPackagePrivate()) {
      return false;
    }
    // Mangling is decided at the root(s) of the Java override chain and inherited by overriders.
    return Stream.concat(
            Stream.of(methodDescriptor),
            methodDescriptor.getJavaOverriddenMethodDescriptors().stream())
        .filter(md -> !md.isJavaOverride())
        .anyMatch(md -> !md.getJ2ktOverriddenMethodDescriptors().isEmpty());
  }

  /** Returns true if the specified type is annotated with Wasm. */
  public static boolean isAnnotatedWithWasm(HasAnnotations node) {
    return node.getAnnotation("javaemul.internal.annotations.Wasm") != null;
  }

  /**
   * Returns true if the given type should have a JS prototype populated in Wasm.
   *
   * <p>A new prototype is populated if the type adds exported members or declares native (injected)
   * JS members that are expected to be provided in its constructor or prototype.
   */
  public static boolean hasOwnWasmJsPrototype(TypeDeclaration typeDeclaration) {
    if (typeDeclaration.isNative()) {
      return false;
    }

    if (typeDeclaration.toDescriptor().getDeclaredMemberDescriptors().stream()
        .anyMatch(AstUtils::isExposedToJsViaConstructor)) {
      return true;
    }

    return hasNativeJsMembers(typeDeclaration) || hasNewPrototypeMember(typeDeclaration);
  }

  /**
   * Returns true if the type declares native members that are injected into its constructor or
   * prototype by its '.native.js' file.
   */
  private static boolean hasNativeJsMembers(TypeDeclaration typeDeclaration) {
    return typeDeclaration.toDescriptor().getDeclaredMemberDescriptors().stream()
        .anyMatch(AstUtils::isWasmNativeJsMember);
  }

  private static boolean hasNewPrototypeMember(TypeDeclaration typeDeclaration) {
    if (typeDeclaration.isInterface()) {
      // Interfaces don't really have JavaScript prototypes.
      return false;
    }

    return typeDeclaration.getDeclaredFieldDescriptors().stream()
            .anyMatch(FieldDescriptor::canBeReferencedExternallyForWasm)
        || !typeDeclaration.toDescriptor().getNewlyExposedInstanceJsMethods().isEmpty();
  }

  /**
   * Whether this member causes the constructor to be exported to JavaScript.
   *
   * <p>Note that just having new JsMembers does not necessarily mean the constructor will be
   * exported to JS. In particular, a @JsConstructor of abstract classes or an instance @JsMethod
   * does not cause the constructor to be exported to JS.
   */
  public static boolean isExposedToJsViaConstructor(Member member) {
    return isExposedToJsViaConstructor(member.getDescriptor());
  }

  private static boolean isExposedToJsViaConstructor(MemberDescriptor descriptor) {
    if (descriptor.isConstructor()
        && descriptor.getEnclosingTypeDescriptor().getTypeDeclaration().isAbstract()) {
      // An abstract class constructor is not accessible from JS since the class cannot be directly
      // instantiated and subclassing Wasm classes in JavaScript is currently not supported.
      return false;
    }

    if (descriptor.isInstanceMember()) {
      // Instance members are not accessed through the constructor.
      return false;
    }
    return descriptor.canBeReferencedExternallyForWasm();
  }

  /**
   * Returns true if the member is a native member of a type declared in Wasm that is implemented in
   * a '.native.js' file.
   */
  public static boolean isWasmNativeJsMember(MemberDescriptor descriptor) {
    return descriptor.isNative()
        // Native members that specify a namespace are not part of the type's constructor or
        // prototype and refer to arbitrary JavaScript code instead.
        && !descriptor.hasJsNamespace()
        // Native members annotated with {@code @Wasm} are implemented by the specified Wasm
        // function instead.
        && !isAnnotatedWithWasm(descriptor)
        && !descriptor.getEnclosingTypeDescriptor().isNative();
  }

  /** Returns true if this type defined in Wasm is exported to/visible in JS. */
  public static boolean isWasmJsExportedType(TypeDescriptor typeDescriptor) {
    typeDescriptor = typeDescriptor.toRawTypeDescriptor();
    if (!(typeDescriptor instanceof DeclaredTypeDescriptor dtd)) {
      return false;
    }
    TypeDeclaration typeDeclaration = dtd.getTypeDeclaration();
    return !typeDeclaration.isNative()
        && !isAnnotatedWithWasm(typeDeclaration)
        // Non denotable types are not exported to JS.
        // TODO(b/552059898): Decide how to handle local classes since they are denotable but not
        // referenceable outside their declaration scope.
        && !typeDeclaration.isJsFunctionInterface()
        && !typeDeclaration.isAnonymous()
        // Only source types are exported to JS.
        && typeDeclaration.getOrigin() == TypeDeclaration.Origin.SOURCE;
  }

  /** Creates an expression that evaluates to a Wasm funcref reference. */
  public static Expression createWasmFuncrefExpression(
      SourcePosition sourcePosition,
      MethodDescriptor referencedMethodDescriptor,
      MethodDescriptor interfaceMethodDescriptor) {
    // MethodReferences are special-handled in the backend to generate the funcref pointer. They are
    // otherwise removed by a desugaring pass.
    return MethodReference.builder()
        .setTypeDescriptor(TypeDescriptors.get().javaemulInternalWasmFuncref)
        .setReferencedMethodDescriptor(referencedMethodDescriptor)
        .setInterfaceMethodDescriptor(interfaceMethodDescriptor)
        .setSourcePosition(sourcePosition)
        .build();
  }

  public static boolean isKotlinUnitInstanceAccess(Expression expression) {
    if (expression instanceof FieldAccess fieldAccess) {
      var field = fieldAccess.getTarget();
      return field.getName().equals("INSTANCE")
          && field.getEnclosingTypeDescriptor().isSameBaseType(TypeDescriptors.get().kotlinUnit);
    }
    return false;
  }

  public static void preserveFields(Type type, Collection<FieldDescriptor> excludedFields) {
    var preserveFn =
        TypeDescriptors.get().javaemulInternalValueType.getMethodDescriptorByName("preserve");

    ImmutableList<Expression> fieldReferences =
        type.streamInstanceFields()
            .map(Field::getDescriptor)
            .filter(not(excludedFields::contains))
            .map(f ->
                FieldAccess.builderFrom(f)
                    .setQualifier(new ThisReference(type.getTypeDescriptor()))
                    .build())
            .collect(toImmutableList());

    // This special call will make JsCompiler think that all these fields are used. There is a
    // special pass in JsCompiler that later removes this call itself so they won't exist in the
    // final output.
    var preserveCall =
        MethodCall.builderFrom(preserveFn)
            .setArguments(maybePackageVarargs(preserveFn, fieldReferences))
            .build()
            .makeStatement(SourcePosition.NONE);

    // Add the call to preserve fields in the primary constructor since all other constructors
    // will delegate to it.
    type.getPrimaryConstructor().getBody().getStatements().add(preserveCall);
  }

  /** Returns true if the given method contains any enclosing type field assignments. */
  public static boolean containsEnclosingTypeFieldAssignment(Method method) {
    DeclaredTypeDescriptor enclosingTypeDescriptor =
        method.getDescriptor().getEnclosingTypeDescriptor();
    boolean[] isCompactConstructor = {true};
    method.accept(
        // Nested types can also assign the fields of the enclosing type.
        new AbstractVisitor(NestedTypeTraversal.VISIT) {
          @Override
          public void exitBinaryExpression(BinaryExpression binaryExpression) {
            if (binaryExpression.isSimpleOrCompoundAssignment()
                && binaryExpression.getLeftOperand() instanceof FieldAccess fieldAccess
                && fieldAccess.getTarget().isInstanceMember()
                && fieldAccess.getTarget().isMemberOf(enclosingTypeDescriptor)) {
              isCompactConstructor[0] = false;
            }
          }
        });
    return isCompactConstructor[0];
  }

  private AstUtils() {}
}
