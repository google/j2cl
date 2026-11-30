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
import static com.google.common.base.Preconditions.checkState;

/**
 * Utility functions for expanding assignment, increment and decrement expressions.
 *
 * <p>For example:
 *
 * <ul>
 *   <li>i++ becomes i = i + 1
 *   <li>a = i++ becomes a = (v = i, i = i + 1, v)
 *   <li>a = change().i++ becomes a = (q = change(), v = q.i, q.i = q.i + 1, v)
 * </ul>
 *
 * <p>This kind of rewrite is useful when the numeric type in question is represented by an
 * immutable emulation class or when a conversion operation (such as boxing or unboxing) needs to be
 * inserted between the numeric and assignment stages of an operation.
 */
public class OperationExpansionUtils {
  public static Expression expandCompoundExpression(BinaryExpression binaryExpression) {
    checkArgument(binaryExpression.getOperator().isCompoundAssignment());

    var operator = binaryExpression.getOperator();
    var leftOperand = binaryExpression.getLeftOperand();
    var rightOperand = binaryExpression.getRightOperand();

    var result = MultiExpression.builder();
    var lhs = decomposeLhs(leftOperand, result);

    return result
        .addExpressions(
            assignToLeftOperand(lhs, operator.getUnderlyingBinaryOperator(), rightOperand))
        .build();
  }

  /**
   * Decomposes the lhs of a compound assignment (or the operand of a prefix/postfix expressions
   * introducing temporary variables if necessary.
   */
  private static Expression decomposeLhs(Expression lhs, MultiExpression.Builder result) {
    if (lhs instanceof VariableReference) {
      // The lhs will be modified but it can be safely evaluated twice in a row without caring to
      // avoid double side-effects if expanded. See the counter example showing an incorrect
      // rewrite:
      //     a[++i] += i => a[++i] = a[++i] + x
      return lhs;
    }

    if (lhs instanceof ArrayAccess arrayAccess) {
      return decomposeArrayAccess(arrayAccess, result);
    }
    checkState(lhs instanceof FieldAccess);
    return decomposeFieldAccess((FieldAccess) lhs, result);
  }

  private static FieldAccess decomposeFieldAccess(FieldAccess lhs, MultiExpression.Builder result) {

    if (lhs.getTarget().isStatic()
        || lhs.getQualifier() == null
        || lhs.getQualifier().isEffectivelyInvariant()) {
      return lhs;
    }

    // The qualifier is not guaranteed to be invariant, so evaluate it first and assign to a
    // temporary variable.
    var qualifierVariable = result.addTemporaryVariable("$qualifier", lhs.getQualifier());
    return lhs.toBuilder().setQualifier(qualifierVariable.createReference()).build();
  }

  private static ArrayAccess decomposeArrayAccess(ArrayAccess lhs, MultiExpression.Builder result) {
    var arrayExpression = lhs.getArrayExpression();
    var indexExpression = lhs.getIndexExpression();
    if (arrayExpression.isEffectivelyInvariant() && indexExpression.isEffectivelyInvariant()) {
      return lhs;
    }
    if (!arrayExpression.isEffectivelyInvariant()) {
      arrayExpression = result.addTemporaryVariable("$array", arrayExpression).createReference();
    }
    if (!indexExpression.isEffectivelyInvariant()) {
      indexExpression =
          result
              .addTemporaryVariable("$index", PrimitiveTypes.INT, indexExpression)
              .createReference();
    }
    return ArrayAccess.builder()
        .setArrayExpression(arrayExpression)
        .setIndexExpression(indexExpression)
        .build();
  }

  public static Expression expandExpression(PostfixExpression postfixExpression) {
    var operand = postfixExpression.getOperand();
    var operator = postfixExpression.getOperator();

    var result = MultiExpression.builder();
    var lhs = decomposeLhs(operand, result);

    var valueVariable = result.addTemporaryVariable("$value", operand.getTypeDescriptor(), lhs);

    return result
        .addExpressions(
            // a++; => (let $value = a, a = a + 1, $value)
            assignToLeftOperand(
                lhs.clone(),
                operator.getUnderlyingBinaryOperator(),
                createLiteralOne(operand.getTypeDescriptor())),
            valueVariable.createReference())
        .build();
  }

  public static Expression expandExpression(PrefixExpression prefixExpression) {
    checkArgument(prefixExpression.getOperator().hasSideEffect());

    var operand = prefixExpression.getOperand();
    var operator = prefixExpression.getOperator();

    var result = MultiExpression.builder();
    var lhs = decomposeLhs(operand, result);
    return result
        .addExpressions(
            assignToLeftOperand(
                lhs,
                operator.getUnderlyingBinaryOperator(),
                createLiteralOne(operand.getTypeDescriptor())))
        .build();
  }

  public static Expression expandAssignmentExpression(BinaryExpression binaryExpression) {
    checkArgument(binaryExpression.isSimpleAssignment());

    var result = MultiExpression.builder();
    var newLhs = decomposeLhs(binaryExpression.getLeftOperand(), result);

    Variable returnedVariable;
    var newRhs = binaryExpression.getRightOperand();
    if (newLhs instanceof VariableReference variableReference) {
      // No need to introduce a temporary variable for the result since even if the rhs modifies it,
      // it will be overwritten by the assignment operation itself.
      returnedVariable = variableReference.getTarget();
    } else {
      returnedVariable =
          result.addTemporaryVariable(
              "$value", newLhs.getTypeDescriptor(), binaryExpression.getRightOperand());
      newRhs = returnedVariable.createReference();
    }
    return result
        .addExpressions(newLhs.infixAssign(newRhs), returnedVariable.createReference())
        .build();
  }

  /** Returns number literal with value 1. */
  private static NumberLiteral createLiteralOne(TypeDescriptor typeDescriptor) {
    return new NumberLiteral(typeDescriptor.toUnboxedType(), 1);
  }

  /** Returns assignment in the form of {leftOperand = leftOperand operator (rightOperand)}. */
  private static BinaryExpression assignToLeftOperand(
      Expression leftOperand, BinaryOperator operator, Expression rightOperand) {

    checkArgument(isDecomposedLhs(leftOperand));
    return leftOperand.infixAssign(
        maybeCast(
            leftOperand.getTypeDescriptor(),
            BinaryExpression.builder()
                .setLeftOperand(leftOperand.clone())
                .setOperator(operator)
                .setRightOperand(rightOperand)
                .build()));
  }

  private static boolean isDecomposedLhs(Expression lhs) {
    if (lhs instanceof VariableReference) {
      return true;
    }
    if (lhs instanceof FieldAccess fieldAccess) {
      return fieldAccess.getTarget().isStatic()
          || fieldAccess.getQualifier() == null
          || fieldAccess.getQualifier().isEffectivelyInvariant();
    }
    if (lhs instanceof ArrayAccess arrayAccess) {
      return arrayAccess.getArrayExpression().isEffectivelyInvariant()
          && arrayAccess.getIndexExpression().isEffectivelyInvariant();
    }
    return false;
  }

  // When expanding compound assignments (and prefix/postfix operations) there is an implicit
  // (narrowing) cast that might need to be inserted.
  //
  // Byte b;
  // ++b;
  //
  // is equivalent to
  //
  // Byte b;
  // b = (byte) (b + 1);
  //
  @SuppressWarnings("ReferenceEquality")
  private static Expression maybeCast(TypeDescriptor typeDescriptor, Expression expression) {
    typeDescriptor =
        TypeDescriptors.isBoxedType(typeDescriptor)
            ? typeDescriptor.toUnboxedType()
            : typeDescriptor;
    if (!TypeDescriptors.isNumericPrimitive(typeDescriptor)
        || typeDescriptor == expression.getTypeDescriptor()) {
      return expression;
    }

    return CastExpression.builder()
        .setCastTypeDescriptor(typeDescriptor)
        .setExpression(expression)
        .build();
  }

  private OperationExpansionUtils() {}
}
