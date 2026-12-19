/*
 * Copyright 2026 Google Inc.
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
import static com.google.common.collect.ImmutableList.toImmutableList;

import com.google.common.collect.Streams;
import com.google.j2cl.common.SourcePosition;
import com.google.j2cl.transpiler.ast.MethodDescriptor.ParameterDescriptor;
import java.util.List;
import java.util.stream.Stream;
import javax.annotation.Nullable;

/** Utility for generating Wasm/JS boundary bridges and type conversions. */
public class WasmJsBoundaryUtils {

  /**
   * Generates a bridge method, intended to be exported, that defers to the specified method and
   * does any necessary JS <-> Wasm argument and return value conversions.
   */
  public static Method generateBridge(
      DeclaredTypeDescriptor enclosingTypeDescriptor,
      MethodDescriptor methodDescriptor,
      SourcePosition sourcePosition,
      MethodDescriptor.MethodOrigin origin) {
    MethodDescriptor bridgeMethodDescriptor =
        createBridgeDescriptor(enclosingTypeDescriptor, methodDescriptor, origin);
    List<Variable> parameters =
        AstUtils.createParameterVariables(bridgeMethodDescriptor.getParameterDescriptors());

    return Method.builder()
        .setMethodDescriptor(bridgeMethodDescriptor)
        .setParameters(parameters)
        .addStatements(
            createBridgeTargetInvocation(
                methodDescriptor,
                sourcePosition,
                parameters.stream().map(Variable::createReference).collect(toImmutableList()),
                origin))
        .setJsDocDescription(
            origin.isWasmEntryPoint() ? "Wasm entry point forwarding method." : null)
        .setSourcePosition(sourcePosition)
        .build();
  }

  /**
   * Generates a property getter bridge corresponding to a @JsProperty field, intended to be
   * exported, that returns the value of the specified field, performing any necessary JS <-> Wasm
   * conversions.
   */
  public static Method generateGetterBridge(
      FieldDescriptor fieldDescriptor, SourcePosition sourcePosition) {
    MethodDescriptor bridgeMethodDescriptor = createGetterBridgeDescriptor(fieldDescriptor);

    return Method.builder()
        .setMethodDescriptor(bridgeMethodDescriptor)
        .addStatements(
            ReturnStatement.builder()
                .setExpression(
                    convertToExternal(
                        FieldAccess.builderFrom(fieldDescriptor)
                            .setDefaultInstanceQualifier()
                            .build(),
                        fieldDescriptor.getTypeDescriptor(),
                        bridgeMethodDescriptor.getOrigin().isWasmJsExport()))
                .setSourcePosition(sourcePosition)
                .build())
        .setSourcePosition(sourcePosition)
        .build();
  }

  /**
   * Generates a property setter bridge corresponding to a @JsProperty field, intended to be
   * exported, that sets the value of the specified field, performing any necessary JS <-> Wasm
   * conversions.
   */
  public static Method generateSetterBridge(
      FieldDescriptor fieldDescriptor, SourcePosition sourcePosition) {
    MethodDescriptor bridgeMethodDescriptor = createSetterBridgeDescriptor(fieldDescriptor);
    Variable valueParameter =
        AstUtils.createParameterVariables(bridgeMethodDescriptor.getParameterDescriptors()).get(0);

    return Method.builder()
        .setMethodDescriptor(bridgeMethodDescriptor)
        .setParameters(valueParameter)
        .addStatements(
            FieldAccess.builderFrom(fieldDescriptor)
                .setDefaultInstanceQualifier()
                .build()
                .infixAssign(
                    convertToInternal(
                        valueParameter.createReference(),
                        fieldDescriptor.getTypeDescriptor(),
                        bridgeMethodDescriptor.getOrigin().isWasmJsExport()))
                .makeStatement(sourcePosition))
        .setSourcePosition(sourcePosition)
        .build();
  }

  /**
   * Creates a call to the bridge target method, with necessary JS <-> Wasm conversions of the
   * arguments and return value.
   *
   * <p>The method itself is called; its ABI is only used to convert the arguments and the return
   * value, since it defines the types of the values that flow in and out of the method, which for
   * generalizing bridges are more general than its declared ones.
   */
  private static Statement createBridgeTargetInvocation(
      MethodDescriptor methodDescriptor,
      SourcePosition sourcePosition,
      List<Expression> arguments,
      MethodDescriptor.MethodOrigin origin) {
    MethodDescriptor abiDescriptor = methodDescriptor.getAbiDescriptor();
    // The varargs, if any, are received already collected into an array (see
    // convertAllToInternal), so the converted arguments are passed as is instead of going through
    // AstUtils.maybePackageVarargs, which would package that array again.
    List<Expression> convertedArguments =
        convertAllToInternal(arguments.stream(), abiDescriptor.getParameterDescriptors(), origin);

    if (methodDescriptor.isConstructor()) {
      checkState(
          abiDescriptor
              .getReturnTypeDescriptor()
              .isSameBaseType(methodDescriptor.getEnclosingTypeDescriptor()));
      return ReturnStatement.builder()
          .setExpression(
              NewInstance.builderFrom(methodDescriptor.getDeclarationDescriptor())
                  .setArguments(convertedArguments)
                  .build())
          .setSourcePosition(sourcePosition)
          .build();
    }

    return createBridgeReturnStatement(
        MethodCall.builderFrom(methodDescriptor)
            .setQualifier(
                methodDescriptor.isStatic()
                    ? null
                    : new ThisReference(methodDescriptor.getEnclosingTypeDescriptor()))
            .setArguments(convertedArguments)
            .setStaticDispatch(methodDescriptor.isStatic())
            .setSourcePosition(sourcePosition)
            .build(),
        sourcePosition,
        abiDescriptor.getReturnTypeDescriptor(),
        origin);
  }

  /**
   * Creates the descriptor of the boundary method for {@code descriptor}.
   *
   * <p>The boundary method is named after the method it bridges, but its signature is the external
   * version of the ABI of that method. Everything other than the signature, e.g. the name, the
   * JsInfo and the bridge target, comes from the method itself. Boundary methods for methods with
   * the same name share their Wasm function type, which is consistent only if it is derived from
   * the ABI, since the declared signature of a method might be specialized, e.g. for generalizing
   * bridges or for methods inherited from a parameterized supertype.
   */
  private static MethodDescriptor createBridgeDescriptor(
      DeclaredTypeDescriptor enclosingTypeDescriptor,
      MethodDescriptor descriptor,
      MethodDescriptor.MethodOrigin origin) {
    MethodDescriptor abiDescriptor = descriptor.getAbiDescriptor();
    MethodDescriptor.Builder builder =
        descriptor.toBuilder()
            .setEnclosingTypeDescriptor(enclosingTypeDescriptor)
            .setDeclarationDescriptor(null)
            .makeWasmBoundaryMethod(origin, /* targetDescriptor= */ descriptor)
            .setReturnTypeDescriptor(
                descriptor.isConstructor()
                    ? abiDescriptor.getReturnTypeDescriptor()
                    : getExternalType(
                        abiDescriptor.getReturnTypeDescriptor(), origin.isWasmJsExport()))
            .setParameterDescriptors(
                abiDescriptor.getParameterDescriptors().stream()
                    .map(pd ->
                        pd.toBuilder()
                            .setTypeDescriptor(getExternalParameterType(pd, origin))
                            .setVarargs(false)
                            .build())
                    .collect(toImmutableList()));
    if (descriptor.isConstructor()) {
      // Change constructors to static factory methods.
      builder.setStatic(true).setConstructor(false);
    }
    return builder.build();
  }

  private static MethodDescriptor createGetterBridgeDescriptor(FieldDescriptor fieldDescriptor) {
    var origin = MethodDescriptor.MethodOrigin.WASM_JS_GETTER_EXPORT_BRIDGE;
    MethodDescriptor getterDescriptor = AstUtils.getGetterMethodDescriptor(fieldDescriptor);
    // The synthetic getter of the field is the bridge target, so that the bridge is named and
    // exported after the field, like other boundary methods are after the member they bridge.
    return getterDescriptor.toBuilder()
        .makeWasmBoundaryMethod(origin, /* targetDescriptor= */ getterDescriptor)
        .setReturnTypeDescriptor(
            getExternalType(fieldDescriptor.getTypeDescriptor(), origin.isWasmJsExport()))
        .build();
  }

  private static MethodDescriptor createSetterBridgeDescriptor(FieldDescriptor fieldDescriptor) {
    var origin = MethodDescriptor.MethodOrigin.WASM_JS_SETTER_EXPORT_BRIDGE;
    MethodDescriptor setterDescriptor = AstUtils.getSetterMethodDescriptor(fieldDescriptor);
    // The synthetic setter of the field is the bridge target, so that the bridge is named and
    // exported after the field, like other boundary methods are after the member they bridge.
    return setterDescriptor.toBuilder()
        .makeWasmBoundaryMethod(origin, /* targetDescriptor= */ setterDescriptor)
        .updateParameterTypeDescriptors(
            getExternalType(fieldDescriptor.getTypeDescriptor(), origin.isWasmJsExport()))
        .build();
  }

  /**
   * Generates a static export bridge for a JsFunction interface, intended to be exported via
   * JsFunctionAdaptor.
   */
  public static Method generateJsFunctionBridge(
      DeclaredTypeDescriptor jsFunctionTypeDescriptor, SourcePosition sourcePosition) {
    checkArgument(jsFunctionTypeDescriptor.isJsFunctionInterface());
    MethodDescriptor bridgeMethodDescriptor =
        getJsFunctionBridgeDescriptor(jsFunctionTypeDescriptor);
    MethodDescriptor functionalMethod =
        jsFunctionTypeDescriptor.getJsFunctionMethodDescriptor().getDeclarationDescriptor();
    List<Variable> parameters =
        AstUtils.createParameterVariables(bridgeMethodDescriptor.getParameterDescriptors());

    Variable adaptorParameter = parameters.get(0);
    List<Expression> convertedArguments =
        convertAllToInternal(
            parameters.stream().skip(1).map(Variable::createReference),
            functionalMethod.getParameterDescriptors(),
            bridgeMethodDescriptor.getOrigin());

    WasmFuncrefCall wasmFuncrefCall =
        WasmFuncrefCall.builder()
            .setInstance(adaptorParameter.createReference())
            .setFunctionalInterface(jsFunctionTypeDescriptor.toRawTypeDescriptor())
            .setFuncref(
                FieldAccess.builder()
                    .setQualifier(adaptorParameter.createReference())
                    .setTarget(
                        TypeDescriptors.get()
                            .javaemulInternalJsFunctionAdaptor
                            .getFieldDescriptor("wasmFuncref"))
                    .build())
            .setArguments(convertedArguments)
            .build();

    // static R $js_export_run(JsFunctionAdaptor adaptor, T param) {
    //   return toJs(
    //     adaptor.wasmFuncref(adaptor, fromJs(param)));
    // }
    return Method.builder()
        .setMethodDescriptor(bridgeMethodDescriptor)
        .setParameters(parameters)
        .addStatements(
            createBridgeReturnStatement(
                wasmFuncrefCall,
                sourcePosition,
                functionalMethod.getReturnTypeDescriptor(),
                bridgeMethodDescriptor.getOrigin()))
        .setSourcePosition(sourcePosition)
        .build();
  }

  /** Returns the descriptor of the JsFunction export bridge method on the given interface. */
  public static MethodDescriptor getJsFunctionBridgeDescriptor(
      DeclaredTypeDescriptor jsFunctionTypeDescriptor) {
    checkArgument(jsFunctionTypeDescriptor.isJsFunctionInterface());
    MethodDescriptor functionalMethod =
        jsFunctionTypeDescriptor.getJsFunctionMethodDescriptor().getDeclarationDescriptor();
    return createBridgeDescriptor(
            jsFunctionTypeDescriptor,
            functionalMethod,
            MethodDescriptor.MethodOrigin.WASM_JS_FUNCTION_EXPORT_BRIDGE)
        .toBuilder()
        .setEnclosingTypeDescriptor(jsFunctionTypeDescriptor.toRawTypeDescriptor())
        .setStatic(true)
        .addParameterDescriptors(
            0,
            MethodDescriptor.ParameterDescriptor.create(
                "$instance", TypeDescriptors.get().javaemulInternalJsFunctionAdaptor))
        .build();
  }

  private static Statement createBridgeReturnStatement(
      Expression forwardingExpression,
      SourcePosition sourcePosition,
      TypeDescriptor targetReturnTypeDescriptor,
      MethodDescriptor.MethodOrigin origin) {
    return createBridgeReturnStatement(
        AstUtils.createReturnOrExpressionStatement(
            sourcePosition, forwardingExpression, targetReturnTypeDescriptor),
        targetReturnTypeDescriptor,
        origin);
  }

  private static Statement createBridgeReturnStatement(
      Statement forwardingStatement,
      TypeDescriptor targetReturnTypeDescriptor,
      MethodDescriptor.MethodOrigin origin) {
    if (forwardingStatement instanceof ReturnStatement returnStatement
        && returnStatement.getExpression() != null) {
      // If a value is returned, convert it to an external type.
      return returnStatement.toBuilder()
          .setExpression(
              convertToExternal(
                  returnStatement.getExpression(),
                  targetReturnTypeDescriptor,
                  origin.isWasmJsExport()))
          .build();
    }
    return forwardingStatement;
  }

  /** Returns the Wasm type used at the JS/Wasm boundary for the given parameter. */
  private static TypeDescriptor getExternalParameterType(
      ParameterDescriptor parameterDescriptor, MethodDescriptor.MethodOrigin origin) {
    if (isVarargsPassedAsJsArray(parameterDescriptor, origin)) {
      // JS callers pass the varargs collected into a JS array.
      return TypeDescriptors.get().javaemulInternalWasmExtern;
    }
    return getExternalType(parameterDescriptor.getTypeDescriptor(), origin.isWasmJsExport());
  }

  /** Returns the Wasm type used at the JS/Wasm boundary for the given Java type. */
  public static TypeDescriptor getExternalType(TypeDescriptor typeDescriptor, boolean isExport) {
    typeDescriptor = typeDescriptor.toRawTypeDescriptor();
    if (TypeDescriptors.isJavaLangString(typeDescriptor)) {
      return TypeDescriptors.getNativeStringType().toNullable(typeDescriptor.isNullable());
    }

    if (TypeDescriptors.isPrimitiveLong(typeDescriptor)
        || TypeDescriptors.isBoxedBooleanOrDoubleOrLong(typeDescriptor)
        || TypeDescriptors.isJavaLangObject(typeDescriptor)
        || TypeDescriptors.isSupertypeOfBoxedTypeAsJsPrimitives(typeDescriptor)
        || typeDescriptor.isJsFunctionInterface()
        || typeDescriptor.isJsFunctionImplementation()
        || needsBoundaryExternConversion(typeDescriptor, isExport)) {
      // Use externref since it can either be:
      //   - a JS primitive value (or goog.math.Long) that can also be null,
      //   - a supertype of boxed primitives (e.g. Comparable) that can hold either a JS primitive
      //     or a Wasm object,
      //   - a JsFunction,
      //   - an opaque Wasm object (including JsTypes) when crossing boundaries that do not pass
      //     Wasm types directly (note that depending on the mode—e.g. configureAll exports vs
      //     imports/entry points—exported Wasm types and JsTypes can be passed either as externref
      //     or directly as Wasm types).
      return TypeDescriptors.get()
          .javaemulInternalWasmExtern
          .toNullable(typeDescriptor.isNullable());
    }
    return typeDescriptor;
  }

  /** Converts the given argument for the given parameter to a JS type which can be passed to JS. */
  public static Expression convertToExternal(
      Expression expression, ParameterDescriptor parameterDescriptor, boolean isExport) {
    // A varargs array crosses the boundary as a JS array that the JS import spreads
    // (`...$varargs`):
    //   - arrays of native types (e.g. `NativeType...`) already are JS arrays and are passed as is
    //     by the regular conversion below;
    //   - arrays of all other types that can cross the boundary (e.g. `int...`, `String...`,
    //     `Object...`) are Wasm arrays that need to be copied into a JS array.
    //
    // The type of the parameter determines whether a conversion might be needed, and the type of
    // the argument whether it is actually performed.
    ArrayTypeDescriptor arrayTypeDescriptor = getNonNativeVarargsArrayType(parameterDescriptor);
    if (arrayTypeDescriptor != null) {
      // Avoid conversion if the argument is already a JS array (including WasmExtern from
      // NormalizeArrayCreationsWasm) or null.
      return expression instanceof NullLiteral || expression.getRuntimeTypeDescriptor().isNative()
          ? expression
          : RuntimeMethods.createWasmArrayToJsMethodCall(expression);
    }
    return convertToExternal(expression, parameterDescriptor.getTypeDescriptor(), isExport);
  }

  /** Converts the given expression to a JS type which can be passed to JS. */
  public static Expression convertToExternal(
      Expression expression, TypeDescriptor typeDescriptor, boolean isExport) {
    typeDescriptor = typeDescriptor.toRawTypeDescriptor();
    if (TypeDescriptors.isPrimitiveLong(typeDescriptor)) {
      return RuntimeMethods.createToJsMethodCall(typeDescriptor, expression);
    }
    if (TypeDescriptors.isBoxedBooleanOrDoubleOrLong(typeDescriptor)
        || TypeDescriptors.isJavaLangString(typeDescriptor)
        || TypeDescriptors.isJavaLangObject(typeDescriptor)
        || TypeDescriptors.isSupertypeOfBoxedTypeAsJsPrimitives(typeDescriptor)) {
      return RuntimeMethods.createToJsMethodCall(
          TypeDescriptors.isSupertypeOfBoxedTypeAsJsPrimitives(typeDescriptor)
              ? TypeDescriptors.get().javaLangObject
              : typeDescriptor,
          // TODO(b/545779164): The cast here shouldn't be needed, but the export bridge creator
          // might create the export bridge on specializing/default bridge. In any case when
          // the cast is not really needed it gets optimized away.
          CastExpression.builder()
              .setExpression(expression)
              .setCastTypeDescriptor(typeDescriptor)
              .build());
    }
    if (typeDescriptor.isJsFunctionInterface() || typeDescriptor.isJsFunctionImplementation()) {
      return MethodCall.builderFrom(
              TypeDescriptors.get()
                  .javaemulInternalJsFunctionAdaptor
                  .getMethodDescriptor(
                      "toJs", TypeDescriptors.get().javaemulInternalJsFunctionAdaptor))
          .setArguments(
              CastExpression.builder()
                  .setExpression(expression)
                  .setCastTypeDescriptor(TypeDescriptors.get().javaemulInternalJsFunctionAdaptor)
                  .build())
          .build();
    }
    if (needsBoundaryExternConversion(typeDescriptor, isExport)) {
      return RuntimeMethods.createWasmConvertToExternMethodCall(expression);
    }
    return expression;
  }

  /** Converts the given list of expressions that was received from JS to a Wasm Java type. */
  private static List<Expression> convertAllToInternal(
      Stream<Expression> expressions,
      List<ParameterDescriptor> parameterDescriptors,
      MethodDescriptor.MethodOrigin origin) {
    return Streams.zip(
            expressions,
            parameterDescriptors.stream(),
            (expression, parameterDescriptor) ->
                convertToInternal(expression, parameterDescriptor, origin))
        .collect(toImmutableList());
  }

  /** Converts the given argument received from JS for the given parameter to a Wasm Java type. */
  private static Expression convertToInternal(
      Expression expression,
      ParameterDescriptor parameterDescriptor,
      MethodDescriptor.MethodOrigin origin) {
    if (isVarargsPassedAsJsArray(parameterDescriptor, origin)) {
      return RuntimeMethods.createWasmArrayFromJsMethodCall(
          getNonNativeVarargsArrayType(parameterDescriptor), expression);
    }
    return convertToInternal(
        expression, parameterDescriptor.getTypeDescriptor(), origin.isWasmJsExport());
  }

  /** Converts the given expression that was received from JS to a Wasm Java type. */
  public static Expression convertToInternal(
      Expression expression, TypeDescriptor typeDescriptor, boolean isExport) {
    typeDescriptor = typeDescriptor.toRawTypeDescriptor();
    if (TypeDescriptors.isPrimitiveLong(typeDescriptor)) {
      return RuntimeMethods.createPrimitiveLongFromJsMethodCall(expression);
    }
    if (TypeDescriptors.isBoxedBooleanOrDoubleOrLong(typeDescriptor)
        || TypeDescriptors.isJavaLangString(typeDescriptor)
        || TypeDescriptors.isJavaLangObject(typeDescriptor)) {
      return RuntimeMethods.createFromJsMethodCall(
          (DeclaredTypeDescriptor) typeDescriptor, expression);
    }
    if (TypeDescriptors.isSupertypeOfBoxedTypeAsJsPrimitives(typeDescriptor)) {
      return CastExpression.builder()
          .setExpression(
              RuntimeMethods.createFromJsMethodCall(
                  TypeDescriptors.get().javaLangObject, expression))
          .setCastTypeDescriptor(typeDescriptor)
          .build();
    }
    if (typeDescriptor.isJsFunctionInterface()) {
      return RuntimeMethods.createFromJsMethodCall(
          TypeDescriptors.get().javaemulInternalJsFunctionAdaptor, expression);
    }
    if (typeDescriptor.isJsFunctionImplementation()) {
      // JsFunction implementations extend JsFunctionAdaptor and are passed to JS as JS functions
      // (also when typed as Object), so get the instance back from the function and cast it.
      return CastExpression.builder()
          .setExpression(
              RuntimeMethods.createFromJsMethodCall(
                  TypeDescriptors.get().javaemulInternalJsFunctionAdaptor, expression))
          .setCastTypeDescriptor(typeDescriptor)
          .build();
    }
    if (needsBoundaryExternConversion(typeDescriptor, isExport)) {
      return RuntimeMethods.createWasmConvertToAnyMethodCall(expression, typeDescriptor);
    }
    return expression;
  }

  private static boolean needsBoundaryExternConversion(
      TypeDescriptor typeDescriptor, boolean isExport) {
    typeDescriptor = typeDescriptor.toRawTypeDescriptor();
    return
    // Methods exported by configureAll can pass Wasm reference types directly.
    !isExport
        // Native types are already represented as externref in Wasm.
        && !typeDescriptor.isNative()
        // Primitives (other than long, handled earlier) cross the boundary directly.
        && !typeDescriptor.isPrimitive()
        // Wasm funcrefs are passed as-is for JRE internals.
        && !TypeDescriptors.isWasmFuncref(typeDescriptor);
  }

  /**
   * Returns the type of the given parameter if it is a varargs parameter whose array might need to
   * be converted to cross the Wasm/JS boundary, or {@code null} otherwise.
   *
   * <p>A varargs array crosses the boundary as a JS array that is spread or collected in JS:
   *
   * <ul>
   *   <li>arrays of native types (e.g. {@code NativeType...}) already are JS arrays and are passed
   *       as is by the regular conversions;
   *   <li>arrays of all other types that can cross the boundary (e.g. {@code int...}, {@code
   *       String...}, {@code Object...}) are Wasm arrays that need to be copied to or from a JS
   *       array.
   * </ul>
   */
  @Nullable
  private static ArrayTypeDescriptor getNonNativeVarargsArrayType(
      ParameterDescriptor parameterDescriptor) {
    return parameterDescriptor.isVarargs()
            && parameterDescriptor.getTypeDescriptor().toRawTypeDescriptor()
                instanceof ArrayTypeDescriptor arrayTypeDescriptor
            && !arrayTypeDescriptor.isNativeJsArray()
        ? arrayTypeDescriptor
        : null;
  }

  /**
   * Returns whether JS passes the varargs of the given parameter collected into a JS array, which
   * the export bridge receives as a WasmExtern and converts into the Java varargs array.
   *
   * <p>Exported members and JsFunctions are exposed to JS through functions that collect the
   * varargs into a JS array (see `constructorProxy`, `wrapVarargsMethod` and
   * `bindVarargsJsFunction` in the JsInterop runtime).
   */
  private static boolean isVarargsPassedAsJsArray(
      ParameterDescriptor parameterDescriptor, MethodDescriptor.MethodOrigin origin) {
    return (origin.isWasmJsExport() || origin.isWasmJsFunctionExport())
        && getNonNativeVarargsArrayType(parameterDescriptor) != null;
  }

  private WasmJsBoundaryUtils() {}
}
