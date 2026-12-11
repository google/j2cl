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
package com.google.j2cl.transpiler.passes;

import static com.google.common.collect.ImmutableList.toImmutableList;
import static com.google.j2cl.transpiler.ast.AstUtils.isBoxableJsEnumType;

import com.google.common.collect.ImmutableList;
import com.google.common.collect.Iterables;
import com.google.j2cl.common.SourcePosition;
import com.google.j2cl.common.visitor.NestedTypeTraversal;
import com.google.j2cl.transpiler.ast.AbstractRewriter;
import com.google.j2cl.transpiler.ast.ArrayAccess;
import com.google.j2cl.transpiler.ast.ArrayCreationReference;
import com.google.j2cl.transpiler.ast.ArrayLength;
import com.google.j2cl.transpiler.ast.ArrayLiteral;
import com.google.j2cl.transpiler.ast.ArrayTypeDescriptor;
import com.google.j2cl.transpiler.ast.AssertStatement;
import com.google.j2cl.transpiler.ast.AstUtils;
import com.google.j2cl.transpiler.ast.BinaryExpression;
import com.google.j2cl.transpiler.ast.Block;
import com.google.j2cl.transpiler.ast.BreakStatement;
import com.google.j2cl.transpiler.ast.CastExpression;
import com.google.j2cl.transpiler.ast.ConditionalExpression;
import com.google.j2cl.transpiler.ast.ContinueStatement;
import com.google.j2cl.transpiler.ast.DeclaredTypeDescriptor;
import com.google.j2cl.transpiler.ast.EmbeddedStatement;
import com.google.j2cl.transpiler.ast.Expression;
import com.google.j2cl.transpiler.ast.ExpressionStatement;
import com.google.j2cl.transpiler.ast.ExpressionWithComment;
import com.google.j2cl.transpiler.ast.Field;
import com.google.j2cl.transpiler.ast.FieldDeclarationStatement;
import com.google.j2cl.transpiler.ast.ForEachStatement;
import com.google.j2cl.transpiler.ast.FunctionExpression;
import com.google.j2cl.transpiler.ast.IfStatement;
import com.google.j2cl.transpiler.ast.InstanceOfExpression;
import com.google.j2cl.transpiler.ast.Invocation;
import com.google.j2cl.transpiler.ast.JsConstructorReference;
import com.google.j2cl.transpiler.ast.JsDocCastExpression;
import com.google.j2cl.transpiler.ast.JsDocExpression;
import com.google.j2cl.transpiler.ast.JsForInStatement;
import com.google.j2cl.transpiler.ast.LabeledStatement;
import com.google.j2cl.transpiler.ast.Literal;
import com.google.j2cl.transpiler.ast.LocalClassDeclarationStatement;
import com.google.j2cl.transpiler.ast.LocalFunctionDeclarationStatement;
import com.google.j2cl.transpiler.ast.LoopStatement;
import com.google.j2cl.transpiler.ast.Member;
import com.google.j2cl.transpiler.ast.MemberDescriptor;
import com.google.j2cl.transpiler.ast.MemberReference;
import com.google.j2cl.transpiler.ast.MethodDescriptor.ParameterDescriptor;
import com.google.j2cl.transpiler.ast.MethodLike;
import com.google.j2cl.transpiler.ast.MethodReference;
import com.google.j2cl.transpiler.ast.MultiExpression;
import com.google.j2cl.transpiler.ast.NewArray;
import com.google.j2cl.transpiler.ast.Node;
import com.google.j2cl.transpiler.ast.PatternMatchExpression;
import com.google.j2cl.transpiler.ast.PostfixExpression;
import com.google.j2cl.transpiler.ast.PostfixOperator;
import com.google.j2cl.transpiler.ast.PrefixExpression;
import com.google.j2cl.transpiler.ast.PrefixOperator;
import com.google.j2cl.transpiler.ast.ReturnStatement;
import com.google.j2cl.transpiler.ast.Statement;
import com.google.j2cl.transpiler.ast.SwitchCasePattern;
import com.google.j2cl.transpiler.ast.SwitchConstruct;
import com.google.j2cl.transpiler.ast.SwitchExpression;
import com.google.j2cl.transpiler.ast.SwitchStatement;
import com.google.j2cl.transpiler.ast.SynchronizedStatement;
import com.google.j2cl.transpiler.ast.ThisOrSuperReference;
import com.google.j2cl.transpiler.ast.ThrowStatement;
import com.google.j2cl.transpiler.ast.TryStatement;
import com.google.j2cl.transpiler.ast.TypeDescriptor;
import com.google.j2cl.transpiler.ast.TypeDescriptors;
import com.google.j2cl.transpiler.ast.UnaryExpression;
import com.google.j2cl.transpiler.ast.VariableDeclarationExpression;
import com.google.j2cl.transpiler.ast.VariableReference;
import com.google.j2cl.transpiler.ast.WasmFuncrefCall;
import com.google.j2cl.transpiler.ast.YieldStatement;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Function;
import java.util.stream.Stream;
import javax.annotation.Nullable;

/**
 * Driver for rewriting conversions in different contexts.
 *
 * <p>Traverses the AST, recognizing and categorizing different conversion contexts and dispatching
 * conversion requests in that context.
 */
public final class ConversionContextVisitor extends AbstractRewriter {

  /** Base class for defining how to insert a conversion operation in a given conversion context. */
  protected abstract static class ContextRewriter {

    /** Returns the closest meaningful source position from an enclosing node. */
    public final SourcePosition getSourcePosition() {
      return visitor.getSourcePosition();
    }

    public final Stream<Object> getParents() {
      return visitor.getParents();
    }

    public final Member getCurrentMember() {
      return visitor.getCurrentMember();
    }

    /**
     * An {@code expression} is being used as if it was of a particular type.
     *
     * <p>E.g an assignment like {@code Integer i = 3}, where the {@code int} expression 3 is being
     * used as if it was of {@code Integer} reference type. Thus it might require conversion.
     *
     * <p>But it is also applicable to a receiver in a method call, e.g.
     *
     * <p>
     *
     * <pre><code>
     *    <T extends A> m(...) {
     *      T t;
     *      t.methodOfA()
     *    }
     * </code>
     * </pre>
     *
     * <p>where {@code t} might be used as if it were of type {@code A} but that is not guaranteed
     * at runtime.
     */
    @SuppressWarnings("unused")
    protected Expression rewriteTypeConversionContext(
        TypeDescriptor inferredTypeDescriptor,
        TypeDescriptor runtimeTypeDescriptor,
        Expression expression) {
      return expression;
    }

    /**
     * An {@code expression} is being used as if it was of a particular type where a non-nullable
     * type is required..
     */
    protected Expression rewriteNonNullTypeConversionContext(
        TypeDescriptor inferredTypeDescriptor,
        TypeDescriptor runtimeTypeDescriptor,
        Expression expression) {
      return rewriteTypeConversionContext(
          inferredTypeDescriptor.toNonNullable(),
          runtimeTypeDescriptor.toNonNullable(),
          expression);
    }

    /** An {@code expression} that has been assigned to a field or variable of a particular type. */
    protected Expression rewriteAssignmentContext(
        TypeDescriptor inferredTypeDescriptor,
        TypeDescriptor runtimeTypeDescriptor,
        Expression expression) {
      // Handle generically as a type conversion context.
      return rewriteTypeConversionContext(
          inferredTypeDescriptor, runtimeTypeDescriptor, expression);
    }

    /**
     * An {@code expression} is an operand of a binary numeric expression where the other operand is
     * of type {@code otherOperandTypeDescriptor}.
     */
    @SuppressWarnings("unused")
    protected Expression rewriteBinaryNumericPromotionContext(
        TypeDescriptor otherOperandTypeDescriptor, Expression operand) {
      return operand;
    }

    /** An {@code expression} that is of a JsEnum type and needs boxing. */
    protected Expression rewriteJsEnumBoxingConversionContext(Expression expression) {
      return expression;
    }

    /** A {@code castExpression} requesting an explicit type conversion. */
    protected Expression rewriteCastContext(CastExpression castExpression) {
      return castExpression;
    }

    /** An unchecked {@code castExpression} that normally does not trigger conversions. */
    protected Expression rewriteUncheckedCastContext(CastExpression castExpression) {
      return castExpression;
    }

    /** An {@code expression} that is the subject of an {@code instanceof} expression. */
    protected Expression rewriteInstanceOfContext(Expression expression) {
      return expression;
    }

    /** An {@code expression} that is subject of a switch statement. */
    protected Expression rewriteSwitchSubjectContext(Expression expression, boolean allowsNulls) {
      TypeDescriptor typeDescriptor = expression.getTypeDescriptor();

      return allowsNulls
          ? rewriteTypeConversionContext(
              typeDescriptor, expression.getRuntimeTypeDescriptor(), expression)
          : rewriteNonNullTypeConversionContext(
              typeDescriptor, expression.getRuntimeTypeDescriptor(), expression);
    }

    /** An {@code expression} that is used as a qualifier of a member of a particular type. */
    protected Expression rewriteMemberQualifierContext(
        TypeDescriptor inferredTypeDescriptor,
        TypeDescriptor runtimeTypeDescriptor,
        Expression expression) {
      // Handle generically as a type conversion context.
      return rewriteNonNullTypeConversionContext(
          inferredTypeDescriptor, runtimeTypeDescriptor, expression);
    }

    /** An {@code argument} that is passed to a method as a parameter. */
    protected Expression rewriteMethodInvocationContext(
        ParameterDescriptor inferredParameterDescriptor,
        ParameterDescriptor runtimeParameterDescriptor,
        Expression argument) {
      // By default handle method invocation parameter passing like assignments.
      return rewriteTypeConversionContext(
          inferredParameterDescriptor.getTypeDescriptor(),
          runtimeParameterDescriptor.getTypeDescriptor(),
          argument);
    }

    /**
     * An {@code argument} that is passed to a method as the array containing the vararg arguments.
     */
    protected Expression rewriteVarargsParameterContext(
        ParameterDescriptor inferredParameterDescriptor,
        ParameterDescriptor runtimeParameterDescriptor,
        Expression argument) {
      // The varargs argument has special handling to mimic directly passing the varargs arguments
      // as any other argument. The behavior can be overridden by overriding this method.
      return visitor.rewriteVarargsArgument(
          inferredParameterDescriptor, runtimeParameterDescriptor, argument);
    }

    /**
     * A {@code spreadExpression}, e.g. {@code ...array}, that is an element of an array literal of
     * type {@code inferredTypeDescriptor} (at runtime {@code runtimeTypeDescriptor}), e.g. of the
     * array literal holding the vararg arguments of an invocation.
     *
     * <p>Note that the spread expression stands for all the elements of the array it spreads, which
     * are copied into the array literal, and it is typed as the component type of that array. By
     * default the spread array is processed as if assigned to the type of the array literal.
     */
    protected Expression rewriteSpreadContext(
        ArrayTypeDescriptor inferredTypeDescriptor,
        ArrayTypeDescriptor runtimeTypeDescriptor,
        PrefixExpression spreadExpression) {
      Expression array = spreadExpression.getOperand();
      Expression rewrittenArray =
          rewriteNonNullTypeConversionContext(inferredTypeDescriptor, runtimeTypeDescriptor, array);
      return rewrittenArray == array
          ? spreadExpression
          : spreadExpression.toBuilder().setOperand(rewrittenArray).build();
    }

    /** An {@code expression} that is used as a string. */
    protected Expression rewriteStringContext(Expression expression) {
      return expression;
    }

    /** An {@code operand} that is used in an unary numeric operation. */
    protected Expression rewriteUnaryNumericPromotionContext(Expression operand) {
      return operand;
    }

    /** An {@code operand} that is used a boolean expression. */
    protected Expression rewriteBooleanConversionContext(Expression operand) {
      return operand;
    }

    private ConversionContextVisitor visitor;

    private void setVisitor(ConversionContextVisitor visitor) {
      this.visitor = visitor;
    }
  }

  private final ContextRewriter contextRewriter;

  public ConversionContextVisitor(ContextRewriter contextRewriter) {
    this(NestedTypeTraversal.UNSPECIFIED, contextRewriter);
  }

  public ConversionContextVisitor(
      NestedTypeTraversal nestedTypeTraversal, ContextRewriter contextRewriter) {
    super(nestedTypeTraversal);
    this.contextRewriter = contextRewriter;
    contextRewriter.setVisitor(this);
  }

  @Override
  public ArrayAccess rewriteArrayAccess(ArrayAccess arrayAccess) {
    Expression expression = arrayAccess.getArrayExpression();

    Expression arrayExpression =
        contextRewriter.rewriteNonNullTypeConversionContext(
            expression.getTypeDescriptor(), expression.getRuntimeTypeDescriptor(), expression);
    // The index is always int so gets rewritten with unary numeric promotion context
    Expression indexExpression =
        contextRewriter.rewriteUnaryNumericPromotionContext(arrayAccess.getIndexExpression());

    if (arrayExpression == arrayAccess.getArrayExpression()
        && indexExpression == arrayAccess.getIndexExpression()) {
      return arrayAccess;
    }

    return arrayAccess.toBuilder()
        .setArrayExpression(arrayExpression)
        .setIndexExpression(indexExpression)
        .build();
  }

  @Override
  public ArrayLength rewriteArrayLength(ArrayLength arrayLength) {
    Expression expression = arrayLength.getArrayExpression();

    Expression arrayExpression =
        contextRewriter.rewriteNonNullTypeConversionContext(
            expression.getTypeDescriptor(), expression.getRuntimeTypeDescriptor(), expression);

    if (arrayExpression == arrayLength.getArrayExpression()) {
      return arrayLength;
    }

    return arrayLength.toBuilder().setArrayExpression(arrayExpression).build();
  }

  @Override
  public ArrayLiteral rewriteArrayLiteral(ArrayLiteral arrayLiteral) {
    if (getParent() instanceof Invocation invocation) {
      if (arrayLiteral == Iterables.getLast(invocation.getArguments(), null)
          && invocation.getTarget().isVarargs()) {
        // The expressions in the array literals encapsulating the vararg parameters are handled
        // as invocation parameters so they are skipped here.
        return arrayLiteral;
      }
    }
    // assignment context
    ArrayTypeDescriptor typeDescriptor = arrayLiteral.getTypeDescriptor();
    ImmutableList<Expression> valueExpressions =
        rewriteArrayLiteralElements(
            arrayLiteral,
            e ->
                rewriteTypeConversionContextWithoutDeclaration(
                    typeDescriptor.getComponentTypeDescriptor(), e),
            spread -> contextRewriter.rewriteSpreadContext(typeDescriptor, typeDescriptor, spread));

    if (valueExpressions.equals(arrayLiteral.getValueExpressions())) {
      return arrayLiteral;
    }

    return ArrayLiteral.builder()
        .setTypeDescriptor(typeDescriptor)
        .setValueExpressions(valueExpressions)
        .build();
  }

  @Override
  public AssertStatement rewriteAssertStatement(AssertStatement assertStatement) {

    Expression expression =
        contextRewriter.rewriteBooleanConversionContext(assertStatement.getExpression());
    Expression message =
        assertStatement.getMessage() == null
            ? null
            : rewriteTypeConversionContextWithoutDeclaration(
                TypeDescriptors.get().javaLangObject, assertStatement.getMessage());

    if (message == assertStatement.getMessage() && expression == assertStatement.getExpression()) {
      return assertStatement;
    }

    return assertStatement.toBuilder().setExpression(expression).setMessage(message).build();
  }

  @Override
  public BinaryExpression rewriteBinaryExpression(BinaryExpression binaryExpression) {
    // TODO(rluble): find out if what we do here in letting multiple conversion contexts perform
    // changes on the same binary expression, all in one pass, is the right thing or the wrong
    // thing.

    Expression leftOperand = binaryExpression.getLeftOperand();
    Expression rightOperand = binaryExpression.getRightOperand();

    // assignment context
    if (AstUtils.matchesAssignmentContext(binaryExpression)) {
      rightOperand =
          contextRewriter.rewriteAssignmentContext(
              leftOperand.getTypeDescriptor(),
              leftOperand.getRuntimeTypeDescriptor(),
              rightOperand);
    }

    // binary numeric promotion context
    if (AstUtils.matchesBinaryNumericPromotionContext(binaryExpression)) {
      // TODO(b/206415539): Perform the appropriate rewriting of the lhs for compound assignments.
      if (!binaryExpression.getOperator().isCompoundAssignment()) {
        leftOperand =
            contextRewriter.rewriteBinaryNumericPromotionContext(
                rightOperand.getTypeDescriptor(), leftOperand);
      }
      rightOperand =
          contextRewriter.rewriteBinaryNumericPromotionContext(
              leftOperand.getTypeDescriptor(), rightOperand);
    }

    // string context
    if (AstUtils.matchesStringContext(binaryExpression)) {
      if (!binaryExpression.getOperator().isCompoundAssignment()) {
        leftOperand = contextRewriter.rewriteStringContext(leftOperand);
      }
      rightOperand = contextRewriter.rewriteStringContext(rightOperand);
    }

    /* See JLS 5.6.1. */
    if (binaryExpression.getOperator().isShiftOperator()) {
      if (!binaryExpression.getOperator().isCompoundAssignment()) {
        // the left operand matches a unary numeric promotion context.
        leftOperand = contextRewriter.rewriteUnaryNumericPromotionContext(leftOperand);
      }
      rightOperand = contextRewriter.rewriteUnaryNumericPromotionContext(rightOperand);
    }

    // boolean context
    if (AstUtils.matchesBooleanConversionContext(binaryExpression.getOperator())) {
      if (!binaryExpression.getOperator().isCompoundAssignment()) {
        leftOperand = contextRewriter.rewriteBooleanConversionContext(leftOperand);
      }
      rightOperand = contextRewriter.rewriteBooleanConversionContext(rightOperand);
    }

    // JsEnum boxing conversion context.
    if (AstUtils.matchesJsEnumBoxingConversionContext(binaryExpression)) {
      if (isBoxableJsEnumType(leftOperand.getRuntimeTypeDescriptor())) {
        leftOperand = contextRewriter.rewriteJsEnumBoxingConversionContext(leftOperand);
      }
      if (isBoxableJsEnumType(rightOperand.getRuntimeTypeDescriptor())) {
        rightOperand = contextRewriter.rewriteJsEnumBoxingConversionContext(rightOperand);
      }
    }

    if (leftOperand == binaryExpression.getLeftOperand()
        && rightOperand == binaryExpression.getRightOperand()) {
      return binaryExpression;
    }
    return binaryExpression.toBuilder()
        .setLeftOperand(leftOperand)
        .setRightOperand(rightOperand)
        .build();
  }

  @Override
  public Expression rewriteCastExpression(CastExpression castExpression) {
    if (castExpression.isUnchecked()) {
      // Unchecked casts are expected to hide type conversions from the compiler and do not trigger
      // conversion operations. They should only be used if no conversion operation is expected.
      return contextRewriter.rewriteUncheckedCastContext(castExpression);
    }
    // cast context
    return contextRewriter.rewriteCastContext(castExpression);
  }

  @Override
  public ConditionalExpression rewriteConditionalExpression(
      ConditionalExpression conditionalExpression) {
    // assignment context
    TypeDescriptor typeDescriptor = conditionalExpression.getTypeDescriptor();
    Expression conditionExpression =
        contextRewriter.rewriteBooleanConversionContext(
            conditionalExpression.getConditionExpression());
    Expression trueExpression =
        rewriteTypeConversionContextWithoutDeclaration(
            typeDescriptor, conditionalExpression.getTrueExpression());
    Expression falseExpression =
        rewriteTypeConversionContextWithoutDeclaration(
            typeDescriptor, conditionalExpression.getFalseExpression());

    if (conditionExpression == conditionalExpression.getConditionExpression()
        && trueExpression == conditionalExpression.getTrueExpression()
        && falseExpression == conditionalExpression.getFalseExpression()) {
      return conditionalExpression;
    }
    return conditionalExpression.toBuilder()
        .setConditionExpression(conditionExpression)
        .setTrueExpression(trueExpression)
        .setFalseExpression(falseExpression)
        .build();
  }

  @Override
  public Field rewriteField(Field field) {
    if (field.getInitializer() == null) {
      // Nothing to rewrite.
      return field;
    }

    // assignment context
    Expression initializer =
        contextRewriter.rewriteAssignmentContext(
            field.getDescriptor().getTypeDescriptor(),
            field.getDescriptor().getDeclarationDescriptor().getTypeDescriptor(),
            field.getInitializer());

    if (initializer == field.getInitializer()) {
      return field;
    }

    return field.toBuilder().setInitializer(initializer).build();
  }

  @Nullable
  private Expression rewriteInstanceQualifier(
      Expression qualifier, MemberDescriptor memberDescriptor) {
    if (memberDescriptor.isStatic() || qualifier == null) {
      return qualifier;
    }

    DeclaredTypeDescriptor enclosingTypeDescriptor = memberDescriptor.getEnclosingTypeDescriptor();
    DeclaredTypeDescriptor runtimeEnclosingTypeDescriptor =
        memberDescriptor.getDeclarationDescriptor().getEnclosingTypeDescriptor();
    if (memberDescriptor.isConstructor()) {
      if (!enclosingTypeDescriptor.getTypeDeclaration().isCapturingEnclosingInstance()) {
        return qualifier;
      }
      // This is a constructor call of an inner class; hence the qualifier type is the enclosing
      // class of the class where the method is defined.
      enclosingTypeDescriptor = enclosingTypeDescriptor.getEnclosingTypeDescriptor();
      runtimeEnclosingTypeDescriptor = runtimeEnclosingTypeDescriptor.getEnclosingTypeDescriptor();
    }

    return contextRewriter.rewriteMemberQualifierContext(
        enclosingTypeDescriptor, runtimeEnclosingTypeDescriptor, qualifier);
  }

  @Override
  public LoopStatement rewriteLoopStatement(LoopStatement loopStatement) {
    Expression conditionExpression =
        contextRewriter.rewriteBooleanConversionContext(loopStatement.getConditionExpression());

    if (conditionExpression == loopStatement.getConditionExpression()) {
      return loopStatement;
    }

    return loopStatement.toBuilder().setConditionExpression(conditionExpression).build();
  }

  @Override
  public ForEachStatement rewriteForEachStatement(ForEachStatement forEachStatement) {
    Expression expression = forEachStatement.getIterableExpression();
    Expression iterableExpression =
        contextRewriter.rewriteNonNullTypeConversionContext(
            expression.getTypeDescriptor(), expression.getRuntimeTypeDescriptor(), expression);

    if (iterableExpression == forEachStatement.getIterableExpression()) {
      return forEachStatement;
    }

    return forEachStatement.toBuilder().setIterableExpression(iterableExpression).build();
  }

  @Override
  public JsForInStatement rewriteJsForInStatement(JsForInStatement forInStatement) {
    Expression expression = forInStatement.getIterableExpression();
    Expression iterableExpression =
        contextRewriter.rewriteNonNullTypeConversionContext(
            expression.getTypeDescriptor(), expression.getRuntimeTypeDescriptor(), expression);

    if (iterableExpression == forInStatement.getIterableExpression()) {
      return forInStatement;
    }

    return forInStatement.toBuilder().setIterableExpression(iterableExpression).build();
  }

  @Override
  public Expression rewriteExpression(Expression expression) {
    // Every expression needs to be handled explicitly or excluded here. This is to ensure when new
    // expressions are added to the AST that a conscious decision is made, and avoid the implicit
    // noop rewriting.
    // Expressions that don't need handling include:
    //    - literals (including class literals)
    //    - references (variable references, this and super)
    //    - jsdoc casts (since they are used to specifically avoid rewriting)
    //    - any other expression that only requires its subexpressions to be handled, but don't need
    //      any rewriting themselves (MultiExpression, ExpressionWithComment, VariableDeclarations)

    if (expression instanceof Literal // literals
        || expression instanceof JsConstructorReference
        // expressions that needs only subexpressions to be handled
        || expression instanceof MultiExpression
        || expression instanceof ExpressionWithComment
        || expression instanceof EmbeddedStatement
        || expression instanceof FunctionExpression
        || expression instanceof VariableDeclarationExpression
        || expression instanceof JsDocExpression
        // jsdoc casts
        || expression instanceof JsDocCastExpression
        // references
        || expression instanceof ThisOrSuperReference
        || expression instanceof VariableReference
        || expression instanceof ArrayCreationReference
        || expression instanceof WasmFuncrefCall) {
      // These expressions do not need rewriting.
      return expression;
    }
    throw new IllegalStateException();
  }

  @Override
  public IfStatement rewriteIfStatement(IfStatement ifStatement) {
    Expression conditionExpression =
        contextRewriter.rewriteBooleanConversionContext(ifStatement.getConditionExpression());

    if (conditionExpression == ifStatement.getConditionExpression()) {
      return ifStatement;
    }

    return ifStatement.toBuilder().setConditionExpression(conditionExpression).build();
  }

  @Override
  public MemberReference rewriteInvocation(Invocation invocation) {
    List<Expression> rewrittenArguments = rewriteMethodInvocationContextArguments(invocation);
    if (!rewrittenArguments.equals(invocation.getArguments())) {
      invocation = invocation.toBuilder().setArguments(rewrittenArguments).build();
    }
    return rewriteMemberReference(invocation);
  }

  @Override
  public MemberReference rewriteMemberReference(MemberReference memberReference) {
    Expression rewrittenQualifier =
        rewriteInstanceQualifier(memberReference.getQualifier(), memberReference.getTarget());

    if (rewrittenQualifier == memberReference.getQualifier()) {
      return memberReference;
    }
    return memberReference.toBuilder().setQualifier(rewrittenQualifier).build();
  }

  @Override
  public Node rewriteMethodReference(MethodReference methodReference) {
    return methodReference.toBuilder()
        .setQualifier(
            rewriteInstanceQualifier(
                methodReference.getQualifier(), methodReference.getReferencedMethodDescriptor()))
        .build();
  }

  @Override
  public InstanceOfExpression rewriteInstanceOfExpression(
      InstanceOfExpression instanceOfExpression) {
    Expression expression =
        rewriteInstanceOfOperand(
            instanceOfExpression.getExpression(), instanceOfExpression.getTestTypeDescriptor());

    if (expression != instanceOfExpression.getExpression()) {
      return instanceOfExpression.toBuilder().setExpression(expression).build();
    }

    return instanceOfExpression;
  }

  @Override
  public PatternMatchExpression rewritePatternMatchExpression(
      PatternMatchExpression patternMatchExpression) {
    // A pattern matching expression is an `instanceof` with a pattern on the right hand side, so
    // its left hand side is rewritten the same way as in `instanceof` expressions.
    Expression expression =
        rewriteInstanceOfOperand(
            patternMatchExpression.getExpression(),
            patternMatchExpression.getPattern().getTypeDescriptor());

    if (expression != patternMatchExpression.getExpression()) {
      return patternMatchExpression.toBuilder().setExpression(expression).build();
    }

    return patternMatchExpression;
  }

  private Expression rewriteInstanceOfOperand(
      Expression expression, TypeDescriptor testTypeDescriptor) {
    if (AstUtils.matchesJsEnumBoxingConversionContext(expression, testTypeDescriptor)) {
      return contextRewriter.rewriteJsEnumBoxingConversionContext(expression);
    }
    return contextRewriter.rewriteInstanceOfContext(expression);
  }

  @Override
  public NewArray rewriteNewArray(NewArray newArray) {
    // unary numeric promotion context
    ImmutableList<Expression> dimensionExpressions =
        newArray.getDimensionExpressions().stream()
            .map(contextRewriter::rewriteUnaryNumericPromotionContext)
            .collect(toImmutableList());
    if (dimensionExpressions.equals(newArray.getDimensionExpressions())) {
      return newArray;
    }
    return newArray.toBuilder().setDimensionExpressions(dimensionExpressions).build();
  }

  @Override
  public UnaryExpression rewritePostfixExpression(PostfixExpression postfixExpression) {
    Expression operand = postfixExpression.getOperand();
    // unary numeric promotion context
    if (AstUtils.matchesUnaryNumericPromotionContext(postfixExpression)) {
      operand = contextRewriter.rewriteUnaryNumericPromotionContext(postfixExpression.getOperand());
    } else if (postfixExpression.getOperator() == PostfixOperator.NOT_NULL_ASSERTION) {
      operand =
          contextRewriter.rewriteTypeConversionContext(
              operand.getTypeDescriptor(), operand.getRuntimeTypeDescriptor(), operand);
    }
    if (operand == postfixExpression.getOperand()) {
      return postfixExpression;
    }

    // TODO(b/206415539): Perform the appropriate rewriting for compound assignments.
    return postfixExpression.toBuilder().setOperand(operand).build();
  }

  @Override
  public UnaryExpression rewritePrefixExpression(PrefixExpression prefixExpression) {
    Expression operand = prefixExpression.getOperand();
    if (AstUtils.matchesBooleanConversionContext(prefixExpression.getOperator())) {
      // unary boolean promotion context
      operand = contextRewriter.rewriteBooleanConversionContext(prefixExpression.getOperand());
    } else if (AstUtils.matchesUnaryNumericPromotionContext(prefixExpression)) {
      // unary numeric promotion context
      operand = contextRewriter.rewriteUnaryNumericPromotionContext(prefixExpression.getOperand());
    }

    if (operand == prefixExpression.getOperand()) {
      return prefixExpression;
    }

    // TODO(b/206415539): Perform the appropriate rewriting for compound assignments.
    return prefixExpression.toBuilder().setOperand(operand).build();
  }

  @Override
  public ReturnStatement rewriteReturnStatement(ReturnStatement returnStatement) {
    if (returnStatement.getExpression() == null) {
      // Nothing to rewrite.
      return returnStatement;
    }

    // assignment context
    Expression expression =
        contextRewriter.rewriteTypeConversionContext(
            getEnclosingMethodLike().getDescriptor().getReturnTypeDescriptor(),
            // The ABI return type is the actual return type of the method in the output. For
            // bridges it can be more general than the declared (covariant) return type of their
            // target. Parameters don't need this since they are already typed as in the output.
            getEnclosingMethodLike().getDescriptor().getAbiDescriptor().getReturnTypeDescriptor(),
            returnStatement.getExpression());

    if (expression == returnStatement.getExpression()) {
      return returnStatement;
    }

    return returnStatement.toBuilder().setExpression(expression).build();
  }

  @Override
  public YieldStatement rewriteYieldStatement(YieldStatement yieldStatement) {
    // assignment context
    Expression expression =
        rewriteTypeConversionContextWithoutDeclaration(
            getYieldTargetExpression().getTypeDescriptor(), yieldStatement.getExpression());

    if (expression == yieldStatement.getExpression()) {
      return yieldStatement;
    }

    return yieldStatement.toBuilder().setExpression(expression).build();
  }

  @Override
  public Statement rewriteStatement(Statement statement) {
    // Every statement needs to be handled explicitly or excluded here.
    if (statement instanceof ExpressionStatement
        || statement instanceof Block
        || statement instanceof BreakStatement
        || statement instanceof ContinueStatement
        || statement instanceof FieldDeclarationStatement
        || statement instanceof TryStatement
        || statement instanceof LabeledStatement
        || statement instanceof LocalClassDeclarationStatement
        || statement instanceof LocalFunctionDeclarationStatement) {
      // These statements do not need rewriting.
      return statement;
    }
    throw new IllegalStateException();
  }

  @Override
  public SwitchExpression rewriteSwitchExpression(SwitchExpression switchExpression) {
    return rewriteSwitchConstruct(switchExpression);
  }

  @Override
  public SwitchStatement rewriteSwitchStatement(SwitchStatement switchStatement) {
    return rewriteSwitchConstruct(switchStatement);
  }

  private <T extends SwitchConstruct<T>> T rewriteSwitchConstruct(T switchConstruct) {
    Expression expression =
        contextRewriter.rewriteSwitchSubjectContext(
            switchConstruct.getExpression(), switchConstruct.allowsNulls());

    if (expression == switchConstruct.getExpression()) {
      return switchConstruct;
    }

    return switchConstruct.toBuilder().setExpression(expression).build();
  }

  @Override
  public SwitchCasePattern rewriteSwitchCasePattern(SwitchCasePattern switchCasePattern) {
    if (switchCasePattern.getGuard() == null) {
      // Nothing to rewrite.
      return switchCasePattern;
    }

    // boolean context
    Expression guard =
        contextRewriter.rewriteBooleanConversionContext(switchCasePattern.getGuard());

    if (guard == switchCasePattern.getGuard()) {
      return switchCasePattern;
    }

    return switchCasePattern.toBuilder().setGuard(guard).build();
  }

  @Override
  public SynchronizedStatement rewriteSynchronizedStatement(
      SynchronizedStatement synchronizedStatement) {
    // unary numeric promotion
    return synchronizedStatement.toBuilder()
        .setExpression(
            contextRewriter.rewriteNonNullTypeConversionContext(
                synchronizedStatement.getExpression().getTypeDescriptor(),
                TypeDescriptors.get().javaLangObject,
                synchronizedStatement.getExpression()))
        .build();
  }

  @Override
  public ThrowStatement rewriteThrowStatement(ThrowStatement throwStatement) {
    Expression expression = throwStatement.getExpression();
    return throwStatement.toBuilder()
        .setExpression(
            contextRewriter.rewriteNonNullTypeConversionContext(
                TypeDescriptors.get().javaLangThrowable,
                TypeDescriptors.get().javaLangThrowable,
                expression))
        .build();
  }

  @Override
  public VariableDeclarationExpression rewriteVariableDeclarationExpression(
      VariableDeclarationExpression variableDeclaration) {
    if (variableDeclaration.getInitializer() == null) {
      // Nothing to rewrite.
      return variableDeclaration;
    }

    // assignment context
    Expression initializer =
        rewriteTypeConversionContextWithoutDeclaration(
            variableDeclaration.getVariable().getTypeDescriptor(),
            variableDeclaration.getInitializer());

    if (initializer == variableDeclaration.getInitializer()) {
      return variableDeclaration;
    }

    return variableDeclaration.toBuilder().setInitializer(initializer).build();
  }

  private MethodLike getEnclosingMethodLike() {
    return (MethodLike) getParent(MethodLike.class::isInstance);
  }

  private Expression getYieldTargetExpression() {
    return (Expression)
        getParent(o -> o instanceof SwitchExpression || o instanceof EmbeddedStatement);
  }

  private Expression rewriteTypeConversionContextWithoutDeclaration(
      TypeDescriptor toTypeDescriptor, Expression expression) {
    return contextRewriter.rewriteTypeConversionContext(
        toTypeDescriptor, toTypeDescriptor, expression);
  }

  private List<Expression> rewriteMethodInvocationContextArguments(Invocation invocation) {
    ImmutableList<ParameterDescriptor> inferredParameterDescriptors =
        invocation.getTarget().getParameterDescriptors();
    // The ABI parameter types are the actual parameter types of the method in the output. For
    // bridges they can be more general than the declared parameter types.
    ImmutableList<ParameterDescriptor> runtimeParameterDescriptors =
        invocation.getTarget().getAbiDescriptor().getParameterDescriptors();
    List<Expression> argumentExpressions = invocation.getArguments();

    // Look at each param/argument pair.
    List<Expression> newArgumentExpressions = new ArrayList<>();
    for (int argIndex = 0; argIndex < inferredParameterDescriptors.size(); argIndex++) {
      ParameterDescriptor inferredParameterDescriptor = inferredParameterDescriptors.get(argIndex);
      ParameterDescriptor runtimeParameterDescriptor = runtimeParameterDescriptors.get(argIndex);
      Expression argumentExpression = argumentExpressions.get(argIndex);

      newArgumentExpressions.add(
          runtimeParameterDescriptor.isVarargs()
              // Handle vararg parameters that at this point are inside vararg literals by
              // delegating explicitly to an overrideable handler.
              ? contextRewriter.rewriteVarargsParameterContext(
                  inferredParameterDescriptor, runtimeParameterDescriptor, argumentExpression)
              : contextRewriter.rewriteMethodInvocationContext(
                  inferredParameterDescriptor, runtimeParameterDescriptor, argumentExpression));
    }
    return newArgumentExpressions;
  }

  /** Implements the rewriting of varargs arguments. */
  private Expression rewriteVarargsArgument(
      ParameterDescriptor inferredParameterDescriptor,
      ParameterDescriptor runtimeParameterDescriptor,
      Expression expression) {
    if (!(expression instanceof ArrayLiteral arrayLiteral)) {
      // The vararg was passed directly as an array, not as separate arguments. Process it as one
      // argument.
      return contextRewriter.rewriteMethodInvocationContext(
          inferredParameterDescriptor, runtimeParameterDescriptor, expression);
    }

    return arrayLiteral.toBuilder()
        .setValueExpressions(
            rewriteArrayLiteralElements(
                arrayLiteral,
                // Process each element of the array literal the same way a single argument is
                // processed.
                e ->
                    contextRewriter.rewriteMethodInvocationContext(
                        toComponentParameterDescriptor(inferredParameterDescriptor),
                        toComponentParameterDescriptor(runtimeParameterDescriptor),
                        e),
                spread ->
                    contextRewriter.rewriteSpreadContext(
                        (ArrayTypeDescriptor) inferredParameterDescriptor.getTypeDescriptor(),
                        (ArrayTypeDescriptor) runtimeParameterDescriptor.getTypeDescriptor(),
                        spread)))
        .build();
  }

  /**
   * Rewrites the elements of {@code arrayLiteral} with {@code elementRewriter}, except for spread
   * elements, which are rewritten with {@code spreadRewriter}.
   *
   * <p>Note that a spread element is typed as the component type of the array it spreads, so
   * conversions applied to it as an element would wrap the spread as a whole instead of each of its
   * elements.
   */
  private static ImmutableList<Expression> rewriteArrayLiteralElements(
      ArrayLiteral arrayLiteral,
      Function<Expression, Expression> elementRewriter,
      Function<PrefixExpression, Expression> spreadRewriter) {
    return arrayLiteral.getValueExpressions().stream()
        .map(
            e ->
                e instanceof PrefixExpression prefixExpression
                        && prefixExpression.getOperator() == PrefixOperator.SPREAD
                    ? spreadRewriter.apply(prefixExpression)
                    : elementRewriter.apply(e))
        .collect(toImmutableList());
  }

  /**
   * Converts the varargs ParameterDescriptor into the equivalent ParameterDescriptor for each
   * individual argument.
   */
  private static ParameterDescriptor toComponentParameterDescriptor(
      ParameterDescriptor parameterDescriptor) {
    return parameterDescriptor.toBuilder()
        .setVarargs(false)
        .setTypeDescriptor(
            ((ArrayTypeDescriptor) parameterDescriptor.getTypeDescriptor())
                .getComponentTypeDescriptor())
        .build();
  }
}
