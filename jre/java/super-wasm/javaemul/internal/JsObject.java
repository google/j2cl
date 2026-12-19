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

/**
 * A wrapper class for WasmExtern values representing JavaScript objects.
 *
 * <p>A new wrapper is made each time a JS object is converted to java.lang.Object (see
 * Object.fromJs), so equality and hash codes are those of the wrapped JS object: two wrappers of
 * the same JS object are equal, and e.g. List.indexOf and HashMap work for JS objects.
 */
public class JsObject {
  private WasmExtern extern;

  public JsObject(WasmExtern extern) {
    this.extern = extern;
  }

  public WasmExtern getExtern() {
    return extern;
  }

  @Override
  public boolean equals(Object other) {
    return other instanceof JsObject that && Platform.isSame(extern, that.extern);
  }

  @Override
  public int hashCode() {
    return getIdentityHashCode(extern);
  }

  @JsMethod(namespace = "j2wasm.JsInteropRuntime")
  private static native int getIdentityHashCode(WasmExtern obj);
}
