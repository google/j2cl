/*
 * Copyright 2022 Google Inc.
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
import static com.google.common.collect.ImmutableList.toImmutableList;

import com.google.common.collect.ImmutableList;
import com.google.common.collect.Iterables;
import com.google.j2cl.common.SourcePosition;
import com.google.j2cl.transpiler.ast.AbstractRewriter;
import com.google.j2cl.transpiler.ast.ArrayCreationReference;
import com.google.j2cl.transpiler.ast.ArrayTypeDescriptor;
import com.google.j2cl.transpiler.ast.AstUtils;
import com.google.j2cl.transpiler.ast.CompilationUnit;
import com.google.j2cl.transpiler.ast.Expression;
import com.google.j2cl.transpiler.ast.FunctionExpression;
import com.google.j2cl.transpiler.ast.JsConstructorReference;
import com.google.j2cl.transpiler.ast.MethodDescriptor;
import com.google.j2cl.transpiler.ast.MethodReference;
import com.google.j2cl.transpiler.ast.MultiExpression;
import com.google.j2cl.transpiler.ast.NewArray;
import com.google.j2cl.transpiler.ast.NewInstance;
import com.google.j2cl.transpiler.ast.ReturnStatement;
import com.google.j2cl.transpiler.ast.Statement;
import com.google.j2cl.transpiler.ast.SuperReference;
import com.google.j2cl.transpiler.ast.TypeDescriptor;
import com.google.j2cl.transpiler.ast.Variable;
import java.util.List;
import java.util.stream.Stream;

/** Converts method references into lambdas. */
public class ConvertMethodReferencesToLambdas extends NormalizationPass {

  @Override
  public void applyTo(CompilationUnit compilationUnit) {
    compilationUnit.accept(
        new AbstractRewriter() {
          @Override
          public Expression rewriteMethodReference(MethodReference methodReference) {
            return createMethodReferenceLambda(
                methodReference.getSourcePosition(),
                methodReference.getTypeDescriptor(),
                methodReference.getInterfacedMethodDescriptor(),
                methodReference.getQualifier(),
                methodReference.getReferencedMethodDescriptor());
          }

          @Override
          public Expression rewriteArrayCreationReference(
              ArrayCreationReference arrayCreationReference) {
            return createArrayCreationLambda(
                arrayCreationReference.getSourcePosition(),
                arrayCreationReference.getInterfacedMethodDescriptor(),
                arrayCreationReference.getTargetTypeDescriptor());
          }
        });
  }

  /**
   * Creates a lambda from a method reference, evaluating a non-invariant qualifier eagerly.
   *
   * <p>
   *
   * <pre>{@code
   * q::m into (par1, ..., parN) -> q.m(par1, ..., parN) or
   *           (let $q = q, (par1, ..., parN) -> $q.m(par1, ..., parN)
   * }</pre>
   *
   * <p>depending on whether the qualifier can be evaluated inside the functional expression
   * preserving the original semantics.
   */
  private static Expression createMethodReferenceLambda(
      SourcePosition sourcePosition,
      TypeDescriptor expressionTypeDescriptor,
      MethodDescriptor functionalMethodDescriptor,
      Expression qualifier,
      MethodDescriptor targetMethodDescriptor) {
    MultiExpression.Builder result = MultiExpression.builder();

    if (qualifier != null) {
      // The semantics require that the qualifier be evaluated in the context where the method
      // reference appears, so here we introduce a temporary variable to store the evaluated
      // qualifier, and use it as a qualifier when forwarding the call within the lambda
      // expression.
      qualifier = result.addTemporaryVariableIfNotInvariant("$$q", qualifier);
    }

    return result
        .addExpressions(
            createForwardingLambda(
                sourcePosition,
                expressionTypeDescriptor,
                functionalMethodDescriptor,
                qualifier,
                targetMethodDescriptor))
        .build();
  }

  /**
   * Creates a FunctionExpression described by {@code functionalMethodDescriptor} that forwards to
   * {@code targetMethodDescriptor}.
   */
  private static FunctionExpression createForwardingLambda(
      SourcePosition sourcePosition,
      TypeDescriptor expressionTypeDescriptor,
      MethodDescriptor functionalMethodDescriptor,
      Expression qualifier,
      MethodDescriptor targetMethodDescriptor) {

    // Remove type parameters for the JsFunction method to avoid introducing them in the parameters
    // of the lambda expression. That is done because the type for functions in Closure can not
    // define templates.
    List<Variable> parameters =
        AstUtils.createParameterVariables(functionalMethodDescriptor.getParameterDescriptors());

    ImmutableList<Expression> forwardedArguments =
        parameters.stream().map(Variable::createReference).collect(toImmutableList());
    // Reconcile the qualifier with the forwarded arguments when the reference's qualifier does not
    // match whether the target expects an instance receiver. Constructors are excluded because an
    // inner class's enclosing instance comes from lexical scope rather than the parameter list.
    if (!targetMethodDescriptor.isConstructor()) {
      // A class-name qualifier (modeled as a JsConstructorReference) is not an instance receiver.
      boolean hasQualifier = qualifier != null && !(qualifier instanceof JsConstructorReference);
      boolean needsQualifier =
          !targetMethodDescriptor.isStatic() && !targetMethodDescriptor.isLocalFunction();
      if (needsQualifier && !hasQualifier) {
        // This is a reference to an instance method without an explicit qualifier, e.g.:
        //
        // Class::instanceMethod
        //
        // The first parameter of the functional interface becomes the qualifier for the method
        // call:
        //
        // (a, b) -> { a.instanceMethod(b) }
        checkArgument(!forwardedArguments.isEmpty());
        qualifier = forwardedArguments.getFirst();
        forwardedArguments = forwardedArguments.subList(1, forwardedArguments.size());
      } else if (!needsQualifier && hasQualifier) {
        // This is a reference to a static method or local function but has an explicit qualifier.
        // This path cannot be invoked by Java method references, because references to static
        // methods in Java cannot have qualifiers and local functions do not exist in Java. It can
        // only be a Kotlin extension method, e.g.:
        //
        // q::extensionMethod
        //
        // We pass the qualifier as the first argument of the referenced method:
        //
        // (a, b) -> { extensionMethod(q, a, b) }
        forwardedArguments =
            Stream.concat(Stream.of(qualifier), forwardedArguments.stream())
                .collect(toImmutableList());
        qualifier = null;
      }
    }

    return FunctionExpression.builder()
        .setTypeDescriptor(expressionTypeDescriptor)
        .setJsAsync(targetMethodDescriptor.isJsAsync() || functionalMethodDescriptor.isJsAsync())
        .setParameters(parameters)
        .setStatements(
            createLambdaBody(
                sourcePosition,
                functionalMethodDescriptor.getReturnTypeDescriptor(),
                qualifier,
                targetMethodDescriptor,
                forwardedArguments))
        .setSourcePosition(sourcePosition)
        .build();
  }

  private static Statement createLambdaBody(
      SourcePosition sourcePosition,
      TypeDescriptor returnTypeDescriptor,
      Expression qualifier,
      MethodDescriptor targetMethodDescriptor,
      List<Expression> arguments) {
    int parameterCount = targetMethodDescriptor.getParameterTypeDescriptors().size();
    checkArgument(
        arguments.size() == parameterCount
            || (targetMethodDescriptor.isVarargs() && arguments.size() >= parameterCount - 1));
    List<Expression> packagedArguments =
        AstUtils.maybePackageVarargs(targetMethodDescriptor, arguments);

    if (targetMethodDescriptor.isConstructor()) {
      // Converts A::new into `return new A(par1, ..., parN)` (or `return B.this.new A(...)` once
      // implicit instance qualifiers are resolved), or an expression statement if void-returning.
      return AstUtils.createReturnOrExpressionStatement(
          sourcePosition,
          NewInstance.builderFrom(targetMethodDescriptor)
              .setQualifier(qualifier)
              .setArguments(packagedArguments)
              .build(),
          returnTypeDescriptor);
    }

    // Converts q::m / A::m / super::m into `return q.m(par1, ..., parN)` (or an expression
    // statement if void-returning).
    return AstUtils.createForwardingStatement(
        sourcePosition,
        qualifier,
        targetMethodDescriptor,
        /* isStaticDispatch= */ qualifier instanceof SuperReference,
        packagedArguments,
        returnTypeDescriptor);
  }

  /**
   * Creates a lambda that implements an array creation method reference.
   *
   * <p>
   *
   * <pre>{@code convert A[]::new into (size) -> new A[size]} </pre>
   */
  private static Expression createArrayCreationLambda(
      SourcePosition sourcePosition,
      MethodDescriptor functionalMethodDescriptor,
      ArrayTypeDescriptor arrayType) {

    // Array creation method references always have exactly one parameter.
    Variable parameter =
        Iterables.getOnlyElement(
            AstUtils.createParameterVariables(
                functionalMethodDescriptor.getParameterDescriptors()));

    // The size of the array is the only parameter in the implemented function. It's legal for
    // the source to provide only one dimension parameter to to create a multidimensional array
    // but our AST expects NewArray nodes to provide an expression for each dimension in the
    // array type, hence the missing dimensions are padded with null.
    ImmutableList<Expression> dimensionExpressions =
        ImmutableList.<Expression>builder()
            .add(parameter.createReference())
            .addAll(AstUtils.createListOfNullValues(arrayType.getDimensions() - 1))
            .build();

    return FunctionExpression.builder()
        .setTypeDescriptor(functionalMethodDescriptor.getEnclosingTypeDescriptor())
        .setParameters(parameter)
        .setStatements(
            ReturnStatement.builder()
                .setExpression(
                    NewArray.builder()
                        .setTypeDescriptor(arrayType)
                        .setDimensionExpressions(dimensionExpressions)
                        .build())
                .setSourcePosition(sourcePosition)
                .build())
        .setSourcePosition(sourcePosition)
        .build();
  }
}
