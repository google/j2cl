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
package javaemul.internal;

import javaemul.internal.annotations.Wasm;
import jsinterop.annotations.JsPackage;
import jsinterop.annotations.JsType;

/** A special class that to deal with JavaScript values as externs in Wasm. */
@JsType(isNative = true, name = "*", namespace = JsPackage.GLOBAL)
public class WasmExtern {

  @Wasm("any.convert_extern")
  public static native WasmAny convertToAny(WasmExtern t);

  @Wasm("extern.convert_any")
  public static native WasmExtern convertToExtern(Object t);

  @Wasm("ref.cast (ref null $java.lang.Object)")
  public static native <T> T convertToJava(WasmAny obj);

  private WasmExtern() {}
}
