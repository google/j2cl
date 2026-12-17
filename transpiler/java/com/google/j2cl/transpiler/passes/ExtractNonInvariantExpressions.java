/*
 * Copyright 2021 Google Inc.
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

import com.google.j2cl.transpiler.ast.AbstractRewriter;
import com.google.j2cl.transpiler.ast.Block;
import com.google.j2cl.transpiler.ast.CompilationUnit;
import com.google.j2cl.transpiler.ast.Expression;
import com.google.j2cl.transpiler.ast.InstanceOfExpression;
import com.google.j2cl.transpiler.ast.MethodCall;
import com.google.j2cl.transpiler.ast.MultiExpression;
import com.google.j2cl.transpiler.ast.Statement;
import com.google.j2cl.transpiler.ast.SwitchStatement;
import com.google.j2cl.transpiler.ast.TypeDescriptors;
import com.google.j2cl.transpiler.ast.Variable;
import com.google.j2cl.transpiler.ast.VariableDeclarationExpression;

/**
 * Extracts non-invariant expressions into local variables to avoid double evaluation.
 *
 * <p>Wasm does not provide a good alternative solution that could be used at generation time, e.g.
 * a 'dup' instruction which would allow duplicating a value in the stack.
 */
public class ExtractNonInvariantExpressions extends NormalizationPass {

  @Override
  public void applyTo(CompilationUnit compilationUnit) {
    compilationUnit.accept(
        new AbstractRewriter() {
          @Override
          public Expression rewriteInstanceOfExpression(InstanceOfExpression instanceOfExpression) {
            var expression = instanceOfExpression.getExpression();

            // instanceof Interface evaluates the expression twice.
            if (instanceOfExpression.getTestTypeDescriptor().isInterface()
                && !expression.isEffectivelyInvariant()) {
              var result = MultiExpression.builder();
              // The subject of an instanceof is not in an assignment context, so no erasure cast
              // is inserted for it (e.g. `list.get(0) instanceof Iface`). Type the temporary with
              // the erased type to keep the generated local.set valid.
              var temporaryType =
                  expression.getTypeDescriptor().isNative()
                      ? expression.getTypeDescriptor()
                      : TypeDescriptors.get().javaLangObject;
              var expressionVariable =
                  result.addTemporaryVariable("$expression", temporaryType, expression);
              return result
                  .addExpressions(
                      instanceOfExpression.toBuilder()
                          .setExpression(expressionVariable.createReference())
                          .build())
                  .build();
            }
            return instanceOfExpression;
          }

          @Override
          public Expression rewriteMethodCall(MethodCall methodCall) {
            if (!methodCall.isPolymorphic() || methodCall.getQualifier().isEffectivelyInvariant()) {
              return methodCall;
            }

            // The qualifier is evaluated again after the arguments to retrieve the method to
            // dispatch to, so it needs to be invariant to the side effects of the arguments.
            var result = MultiExpression.builder();
            var qualifierVariable =
                result.addTemporaryVariable("$qualifier", methodCall.getQualifier());
            return result
                .addExpressions(
                    methodCall.toBuilder()
                        .setQualifier(qualifierVariable.createReference())
                        .build())
                .build();
          }

          @Override
          public Statement rewriteSwitchStatement(SwitchStatement switchStatement) {
            var expression = switchStatement.getExpression();
            if (!expression.isEffectivelyInvariant()) {
              var switchVariable =
                  Variable.builder()
                      .setName("$expression")
                      .setFinal(true)
                      .setTypeDescriptor(expression.getTypeDescriptor())
                      .build();
              return Block.builder()
                  .setStatements(
                      VariableDeclarationExpression.builder()
                          .setVariable(switchVariable)
                          .setInitializer(expression)
                          .build()
                          .makeStatement(switchStatement.getSourcePosition()),
                      switchStatement.toBuilder()
                          .setExpression(switchVariable.createReference())
                          .build())
                  .build();
            }
            return switchStatement;
          }
        });
  }
}
