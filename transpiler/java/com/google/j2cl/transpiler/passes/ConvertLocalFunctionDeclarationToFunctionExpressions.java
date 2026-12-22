/*
 * Copyright 2025 Google Inc.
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

import static com.google.common.base.Preconditions.checkNotNull;
import static com.google.common.collect.ImmutableList.toImmutableList;

import com.google.common.collect.ImmutableList;
import com.google.common.collect.Iterables;
import com.google.j2cl.transpiler.ast.AbstractRewriter;
import com.google.j2cl.transpiler.ast.CompilationUnit;
import com.google.j2cl.transpiler.ast.DeclaredTypeDescriptor;
import com.google.j2cl.transpiler.ast.FunctionExpression;
import com.google.j2cl.transpiler.ast.JsInfo;
import com.google.j2cl.transpiler.ast.LocalFunctionDeclarationStatement;
import com.google.j2cl.transpiler.ast.MethodCall;
import com.google.j2cl.transpiler.ast.MethodDescriptor;
import com.google.j2cl.transpiler.ast.Node;
import com.google.j2cl.transpiler.ast.Statement;
import com.google.j2cl.transpiler.ast.TypeDeclaration;
import com.google.j2cl.transpiler.ast.TypeDeclaration.Kind;
import com.google.j2cl.transpiler.ast.TypeDescriptor;
import com.google.j2cl.transpiler.ast.TypeVariable;
import com.google.j2cl.transpiler.ast.Variable;
import com.google.j2cl.transpiler.ast.VariableDeclarationExpression;
import com.google.j2cl.transpiler.ast.Visibility;
import java.util.HashMap;
import java.util.Map;

/**
 * Rewrites local function declarations to a variable assignment to a function expression and
 * rewrite the call accordingly.
 *
 * <p>For example:
 *
 * <pre>{@code
 * fun foo(): Int {
 *   fun local(a: Int): Int {
 *     return a + 1;
 *   }
 *   return local(1);
 * }
 * }</pre>
 *
 * <p>is rewritten to:
 *
 * <pre>{@code
 * fun foo(): Int {
 *   var local: $LocalFunctionJsFunction0 =  { a: Int -> a + 1; }
 *   return local.local(1);
 * }
 * }</pre>
 */
public class ConvertLocalFunctionDeclarationToFunctionExpressions extends NormalizationPass {

  @Override
  public void applyTo(CompilationUnit compilationUnit) {

    Map<MethodDescriptor, Variable> localFunctionVariableByMethodDescriptor = new HashMap<>();
    compilationUnit.accept(
        new AbstractRewriter() {
          // Keep a counter to make all the synthetic jsfunction types unique.
          private int jsFunctionTypeIndex = 0;

          @Override
          public Statement rewriteLocalFunctionDeclarationStatement(
              LocalFunctionDeclarationStatement localFunctionDeclarationStatement) {

            MethodDescriptor localFunctionMethodDescriptor =
                localFunctionDeclarationStatement.getDescriptor();

            TypeDescriptor jsFunctionTypeDescriptor =
                createJsFunctionTypeDeclaration(
                        localFunctionMethodDescriptor, jsFunctionTypeIndex++)
                    .toDescriptor();

            FunctionExpression functionExpression =
                FunctionExpression.builder()
                    .setParameters(localFunctionDeclarationStatement.getParameters())
                    .setStatements(localFunctionDeclarationStatement.getBody().getStatements())
                    .setTypeDescriptor(jsFunctionTypeDescriptor)
                    .setSourcePosition(localFunctionDeclarationStatement.getSourcePosition())
                    .setJsAsync(localFunctionMethodDescriptor.isJsAsync())
                    .build();

            Variable variable =
                Variable.builder()
                    .setName(localFunctionMethodDescriptor.getName())
                    .setTypeDescriptor(jsFunctionTypeDescriptor)
                    .setFinal(true)
                    .build();

            localFunctionVariableByMethodDescriptor.put(
                localFunctionMethodDescriptor.getDeclarationDescriptor(), variable);

            return VariableDeclarationExpression.builder()
                .setVariable(variable)
                .setInitializer(functionExpression)
                .build()
                .makeStatement(localFunctionDeclarationStatement.getSourcePosition());
          }
        });

    compilationUnit.accept(
        new AbstractRewriter() {

          @Override
          public Node rewriteMethodCall(MethodCall methodCall) {
            MethodDescriptor target = methodCall.getTarget();
            if (!target.isLocalFunction()) {
              return methodCall;
            }

            Variable variable =
                checkNotNull(
                    localFunctionVariableByMethodDescriptor.get(target.getDeclarationDescriptor()));

            MethodDescriptor newTarget =
                checkNotNull(
                        ((DeclaredTypeDescriptor) variable.getTypeDescriptor())
                            .getJsFunctionMethodDescriptor())
                    .specializeTypeVariables(target.getLocalParameterization());

            return methodCall.toBuilder()
                .setQualifier(variable.createReference())
                .setTarget(newTarget)
                .build();
          }
        });
  }

  private static TypeDeclaration createJsFunctionTypeDeclaration(
      MethodDescriptor localFunctionMethodDescriptor, int jsFunctionTypeIndex) {
    TypeDeclaration enclosingTypeDeclaration =
        localFunctionMethodDescriptor.getEnclosingTypeDescriptor().getTypeDeclaration();

    String typeName = "$LocalFunctionJsFunction" + jsFunctionTypeIndex;

    var classComponents = enclosingTypeDeclaration.synthesizeInnerClassComponents(typeName);

    return TypeDeclaration.builder()
        .setEnclosingTypeDeclaration(enclosingTypeDeclaration)
        // The type parameters in scope of the local function are split between the JsFunction
        // interface and its method:
        //
        //   @JsFunction
        //   interface I<type parameters of the enclosing types and functions> {
        //     <type parameters of the local function> R f(...);
        //   }
        //
        // The type parameters of the enclosing types and functions are fixed for a given reference
        // to the local function, so they are declared on the interface and become type arguments of
        // its uses. Unlike inner classes, a nested interface does not include the type parameters
        // of its enclosing types, so they need to be declared explicitly. The local function's own
        // type parameters can be instantiated differently at each call through the same reference,
        // so they stay on the method; declaring them on the interface would make the method
        // monomorphic.
        .setTypeParameterDescriptors(getEnclosingTypeParameters(localFunctionMethodDescriptor))
        .setClassComponents(classComponents)
        .setJsFunctionInterface()
        .setDeclaredMethodDescriptorsFactory(td ->
            ImmutableList.of(
                createJsFunctionMethodDescriptor(td.toDescriptor(), localFunctionMethodDescriptor)))
        .setSingleAbstractMethodDescriptorFactory(
            td -> Iterables.getOnlyElement(td.getDeclaredMethodDescriptors()))
        .setVisibility(Visibility.PUBLIC)
        .setKind(Kind.INTERFACE)
        .build();
  }

  private static MethodDescriptor createJsFunctionMethodDescriptor(
      DeclaredTypeDescriptor jsfunctionTypeDescriptor, MethodDescriptor singleAbstractMethod) {
    return singleAbstractMethod.toBuilder()
        .setTypeParameterTypeDescriptors(getOwnTypeParameters(singleAbstractMethod))
        .setDeclarationDescriptor(null)
        .setEnclosingTypeDescriptor(jsfunctionTypeDescriptor)
        .setEnclosingMethodDescriptor(null)
        .setVisibility(Visibility.PUBLIC)
        .setOriginalJsInfo(JsInfo.NONE)
        .setNative(false)
        .build();
  }

  /**
   * Returns the type parameters in scope of the local function that are declared by its enclosing
   * types and methods.
   */
  private static ImmutableList<TypeVariable> getEnclosingTypeParameters(
      MethodDescriptor localFunctionMethodDescriptor) {
    ImmutableList.Builder<TypeVariable> typeParameters = ImmutableList.builder();

    // The type parameters of the enclosing types are only in scope in instance members.
    MethodDescriptor memberDescriptor = localFunctionMethodDescriptor;
    while (memberDescriptor.getEnclosingMethodDescriptor() != null) {
      memberDescriptor = memberDescriptor.getEnclosingMethodDescriptor();
    }
    if (!memberDescriptor.isStatic()) {
      typeParameters.addAll(
          localFunctionMethodDescriptor
              .getEnclosingTypeDescriptor()
              .getTypeDeclaration()
              .getTypeParameterDescriptors());
    }

    MethodDescriptor enclosingMethodDescriptor =
        localFunctionMethodDescriptor.getEnclosingMethodDescriptor();
    if (enclosingMethodDescriptor != null) {
      typeParameters.addAll(enclosingMethodDescriptor.getTypeParameterTypeDescriptors());
    }
    return typeParameters.build();
  }

  /**
   * Returns the type parameters declared by the local function itself, excluding the ones of its
   * enclosing types and methods.
   */
  private static ImmutableList<TypeVariable> getOwnTypeParameters(
      MethodDescriptor localFunctionMethodDescriptor) {
    ImmutableList<TypeVariable> enclosingTypeParameters =
        getEnclosingTypeParameters(localFunctionMethodDescriptor);
    return localFunctionMethodDescriptor.getTypeParameterTypeDescriptors().stream()
        .filter(t -> !enclosingTypeParameters.contains(t))
        .collect(toImmutableList());
  }
}
