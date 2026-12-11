/*
 * Copyright 2023 Google Inc.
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
import static com.google.common.collect.ImmutableList.toImmutableList;
import static com.google.j2cl.transpiler.ast.AstUtils.isAnnotatedWithWasm;

import com.google.common.collect.Streams;
import com.google.j2cl.transpiler.ast.AbstractRewriter;
import com.google.j2cl.transpiler.ast.CastExpression;
import com.google.j2cl.transpiler.ast.CompilationUnit;
import com.google.j2cl.transpiler.ast.Expression;
import com.google.j2cl.transpiler.ast.Invocation;
import com.google.j2cl.transpiler.ast.Method;
import com.google.j2cl.transpiler.ast.MethodDescriptor;
import com.google.j2cl.transpiler.ast.NullLiteral;
import com.google.j2cl.transpiler.ast.RuntimeMethods;
import com.google.j2cl.transpiler.ast.TypeDescriptor;
import com.google.j2cl.transpiler.ast.TypeDescriptors;
import com.google.j2cl.transpiler.ast.WasmJsBoundaryUtils;

/**
 * Rewrites native method declarations for Wasm imports and inserts conversions for values crossing
 * the JS/Wasm boundary (in native method invocations, casts, and assignments).
 */
public class InsertWasmJsBoundaryConversions extends NormalizationPass {
  @Override
  public void applyTo(CompilationUnit compilationUnit) {
    // TODO(b/540393685): Make this handling of the different boundaries more uniform by:
    //  - converting the native method declarations together with the handling of exported methods.
    //  - handling all the boundary type conversions using the `fromJs` and `toJs` infrastructure
    //    for the different types.
    rewriteNativeMethodDeclarations(compilationUnit);
    insertConversionsForNativeMethodCalls(compilationUnit);
    insertConversionsInCastsAndAssignments(compilationUnit);
  }

  /**
   * Rewrites native method declarations to use the appropriate types at the boundary so that the
   * import declarations have the correct types.
   */
  private static void rewriteNativeMethodDeclarations(CompilationUnit compilationUnit) {
    compilationUnit
        .streamTypes()
        .forEach(type ->
            type.getMembers()
                .replaceAll(member ->
                    member instanceof Method method
                        ? rewriteNativeMethodDeclaration(method)
                        : member));
  }

  private static Method rewriteNativeMethodDeclaration(Method method) {
    MethodDescriptor descriptor = method.getDescriptor();
    if (!isNativeJsMethod(descriptor)) {
      return method;
    }

    // Replace the types of the parameter variables.
    method
        .getParameters()
        .forEach(p -> p.setTypeDescriptor(getExternalType(p.getTypeDescriptor())));
    // Replace the method descriptor.
    return method.toBuilder()
        .setMethodDescriptor(createNativeImportMethodDescriptor(descriptor))
        .build();
  }

  private static MethodDescriptor createNativeImportMethodDescriptor(MethodDescriptor descriptor) {
    checkState(descriptor.getBridgeTarget() == null);
    return descriptor.transform(
        builder ->
            builder
                .makeNativeImport(descriptor)
                .setReturnTypeDescriptor(getExternalType(builder.getReturnTypeDescriptor()))
                .setParameterDescriptors(
                    descriptor.getParameterDescriptors().stream()
                        .map(
                            pd ->
                                pd.toBuilder()
                                    .setTypeDescriptor(getExternalType(pd.getTypeDescriptor()))
                                    .setVarargs(false)
                                    .build())
                        .collect(toImmutableList())));
  }

  /**
   * Inserts JS/Wasm boundary conversions for arguments and return values of native method
   * invocations.
   */
  private static void insertConversionsForNativeMethodCalls(CompilationUnit compilationUnit) {
    compilationUnit.accept(
        new AbstractRewriter() {
          @Override
          public Expression rewriteInvocation(Invocation invocation) {
            if (!isNativeJsMethod(invocation.getTarget())) {
              return invocation;
            }
            // Insert boundary conversions for parameters and return value of native method
            // invocations.
            MethodDescriptor methodDescriptor = invocation.getTarget().getDeclarationDescriptor();
            Invocation newInvocation =
                invocation.toBuilder()
                    .setArguments(
                        Streams.zip(
                                invocation.getArguments().stream(),
                                methodDescriptor.getParameterDescriptors().stream(),
                                InsertWasmJsBoundaryConversions::convertParameterToExternal)
                            .collect(toImmutableList()))
                    .setTarget(createNativeImportMethodDescriptor(methodDescriptor))
                    .build();
            return convertToInternal(newInvocation, methodDescriptor.getReturnTypeDescriptor());
          }
        });
  }

  /** Inserts `Object.fromJs` and `Object.toJs` when needed in type conversion and cast contexts. */
  private static void insertConversionsInCastsAndAssignments(CompilationUnit compilationUnit) {
    compilationUnit.accept(
        new ConversionContextVisitor(
            new ConversionContextVisitor.ContextRewriter() {
              @Override
              public Expression rewriteTypeConversionContext(
                  TypeDescriptor inferredTypeDescriptor,
                  TypeDescriptor runtimeTypeDescriptor,
                  Expression expression) {
                // Use the declared type descriptor as it reflects the underlying Wasm
                // representation of the target (e.g., a type variable with a non-native bound is
                // represented as a Java Object in Wasm even when specialized to a native JsType).
                return maybeInsertObjectBoundaryConversion(runtimeTypeDescriptor, expression);
              }

              @Override
              public Expression rewriteCastContext(CastExpression castExpression) {
                TypeDescriptor toType = castExpression.getCastTypeDescriptor();
                Expression expression = castExpression.getExpression();

                Expression convertedExpression =
                    maybeInsertObjectBoundaryConversion(toType, expression);
                // If the expression was not converted, emit it as is with the cast.
                return convertedExpression == expression ? castExpression : convertedExpression;
              }

              @Override
              public Expression rewriteUncheckedCastContext(CastExpression castExpression) {
                // Even unchecked casts (e.g. from @UncheckedCast or smart casts) between Java and
                // native JS types must be converted across the Wasm/JS boundary since they have
                // disjoint representations in Wasm.
                return rewriteCastContext(castExpression);
              }

              @Override
              public Expression rewriteInstanceOfContext(Expression expression) {
                // `instanceof` non-native type checks (the only allowed in the Wasm backend)
                // operate on the `any` type hierarchy (cannot be performed directly on `extern`) so
                // we treat it as a boundary crossing.
                return rewriteTypeConversionContext(
                    TypeDescriptors.get().javaLangObject,
                    TypeDescriptors.get().javaLangObject,
                    expression);
              }
            }));
  }

  /**
   * Inserts {@code Object.fromJs} or {@code Object.toJs} conversion method calls when converting
   * between Java reference types and native JavaScript types.
   */
  private static Expression maybeInsertObjectBoundaryConversion(
      TypeDescriptor toTypeDescriptor, Expression expression) {
    if (expression instanceof NullLiteral) {
      return expression;
    }

    // Use the runtime type descriptor as it reflects the underlying Wasm representation of the
    // expression (e.g., a method call or field access whose declared type is a type variable with
    // a non-native bound evaluates to a Java Object in Wasm even when specialized to a native
    // JsType).
    TypeDescriptor fromTypeDescriptor = expression.getRuntimeTypeDescriptor();

    if (!toTypeDescriptor.isNative() && fromTypeDescriptor.isNative()) {
      // Assignment or cast from native JS to Java.
      Expression fromJs =
          RuntimeMethods.createFromJsMethodCall(TypeDescriptors.get().javaLangObject, expression);
      // Cast to the target type to give it the correct type. This cannot be handled by making
      // `Object.fromJs` generic because this pass runs after erasure casts are inserted.
      if (!TypeDescriptors.isJavaLangObject(toTypeDescriptor.toRawTypeDescriptor())) {
        return CastExpression.builder()
            .setExpression(fromJs)
            .setCastTypeDescriptor(toTypeDescriptor)
            .build();
      }
      return fromJs;
    }

    if (toTypeDescriptor.isNative() && !fromTypeDescriptor.isNative()) {
      // Assignment or cast from Java to native JS.
      return RuntimeMethods.createToJsMethodCall(TypeDescriptors.get().javaLangObject, expression);
    }

    return expression;
  }

  private static boolean isNativeJsMethod(MethodDescriptor descriptor) {
    return descriptor.isNative() && !isAnnotatedWithWasm(descriptor);
  }

  private static TypeDescriptor getExternalType(TypeDescriptor typeDescriptor) {
    return WasmJsBoundaryUtils.getExternalType(typeDescriptor, /* isExport= */ false);
  }

  private static Expression convertParameterToExternal(
      Expression expression, MethodDescriptor.ParameterDescriptor parameterDescriptor) {
    return WasmJsBoundaryUtils.convertToExternal(
        expression, parameterDescriptor, /* isExport= */ false);
  }

  private static Expression convertToInternal(
      Expression expression, TypeDescriptor typeDescriptor) {
    return WasmJsBoundaryUtils.convertToInternal(expression, typeDescriptor, /* isExport= */ false);
  }
}
