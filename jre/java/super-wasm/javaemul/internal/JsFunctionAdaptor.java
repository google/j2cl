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
package javaemul.internal;

import jsinterop.annotations.JsMethod;

/** A common adapter base class for all Wasm JsFunction types. */
public class JsFunctionAdaptor {
  public WasmExtern jsFuncref;
  public WasmFuncref wasmFuncref;
  public WasmFuncref wasmExportBridgeFuncref;

  public JsFunctionAdaptor(WasmExtern jsFuncref) {
    this.jsFuncref = jsFuncref;
    this.wasmFuncref = null;
  }

  public JsFunctionAdaptor(WasmFuncref wasmFuncref, WasmFuncref wasmExportBridgeFuncref) {
    this.jsFuncref = null;
    this.wasmFuncref = wasmFuncref;
    this.wasmExportBridgeFuncref = wasmExportBridgeFuncref;
  }

  public JsFunctionAdaptor(
      WasmFuncref wasmFuncref, WasmFuncref wasmExportBridgeFuncref, int varargsParamIndex) {
    this.wasmFuncref = wasmFuncref;
    // Eagerly bind the export bridge to the adaptor. This avoids storing the index of the varargs
    // parameter on every JsFunctionAdaptor to bind lazily in toJs(), which is a reasonable
    // trade-off since varargs JsFunctions are mainly used for JS interop.
    this.jsFuncref =
        bindVarargsJsFunction(
            wasmExportBridgeFuncref, WasmExtern.convertToExtern(this), varargsParamIndex);
  }

  /** Converts this JsFunction to a JavaScript function reference. */
  public static WasmExtern toJs(JsFunctionAdaptor adaptor) {
    if (adaptor == null) {
      return null;
    }
    if (adaptor.jsFuncref == null) {
      adaptor.jsFuncref =
          bindJsFunction(adaptor.wasmExportBridgeFuncref, WasmExtern.convertToExtern(adaptor));
    }
    return adaptor.jsFuncref;
  }

  public static JsFunctionAdaptor fromSafeJsFunction(WasmExtern jsFuncref) {
    JsFunctionAdaptor adaptor = (JsFunctionAdaptor) WasmExtern.convertToAny(getAdaptor(jsFuncref));
    if (adaptor == null) {
      adaptor = new JsFunctionAdaptor(jsFuncref);
      setAdaptor(jsFuncref, WasmExtern.convertToExtern(adaptor));
    }
    return adaptor;
  }

  /** Converts a JavaScript function reference to an adaptor callable in Wasm. */
  public static JsFunctionAdaptor fromJs(WasmExtern jsFuncref) {
    return jsFuncref == null ? null : fromSafeJsFunction(jsFuncref);
  }

  @JsMethod(namespace = "j2wasm.JsInteropRuntime", name = "bindJsFunction")
  private static native WasmExtern bindJsFunction(WasmFuncref wasmFuncref, WasmExtern adaptor);

  @JsMethod(namespace = "j2wasm.JsInteropRuntime", name = "bindVarargsJsFunction")
  private static native WasmExtern bindVarargsJsFunction(
      WasmFuncref wasmFuncref, WasmExtern adaptor, int varargsParamIndex);

  @JsMethod(namespace = "j2wasm.JsInteropRuntime", name = "getAdaptor")
  private static native WasmExtern getAdaptor(WasmExtern funcref);

  @JsMethod(namespace = "j2wasm.JsInteropRuntime", name = "setAdaptor")
  private static native void setAdaptor(WasmExtern funcref, WasmExtern adaptor);
}
