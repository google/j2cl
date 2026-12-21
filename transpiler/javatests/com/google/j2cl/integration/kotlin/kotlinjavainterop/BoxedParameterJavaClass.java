/*
 * Copyright 2026 Google Inc.
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *     https://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */
package kotlinjavainterop;

import jsinterop.annotations.JsMethod;
import org.jspecify.annotations.NonNull;

public class BoxedParameterJavaClass<T> {
  public String boxedDoubleMethod(Double value) {
    return "BoxedParameterJavaClass#boxedDoubleMethod";
  }

  @JsMethod
  public String boxedDoubleJsMethod(Double value) {
    return "BoxedParameterJavaClass#boxedDoubleJsMethod";
  }

  public Double boxedDoubleReturningMethod(Double value) {
    return -1.0;
  }

  public Object objectReturningMethod(Double value) {
    return "BoxedParameterJavaClass#objectReturningMethod";
  }

  public String nonNullBoxedDoubleMethod(@NonNull Double value) {
    return "BoxedParameterJavaClass#nonNullBoxedDoubleMethod";
  }

  public String boxedDoubleAndTypeVariableMethod(Double value, T t) {
    return "BoxedParameterJavaClass#boxedDoubleAndTypeVariableMethod";
  }

  public <U> String boxedDoubleGenericMethod(Double value, U u) {
    return "BoxedParameterJavaClass#boxedDoubleGenericMethod";
  }
}
