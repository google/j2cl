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
package autobuilder;

import com.google.auto.value.AutoBuilder;
import jsinterop.annotations.JsIgnore;
import jsinterop.annotations.JsMethod;
import jsinterop.annotations.JsType;

@JsType
public record AutoBuilderJsType(int field, int withJsMethod, int ignored) {

  public static Builder builder() {
    return new AutoBuilder_AutoBuilderJsType_Builder();
  }

  public Builder toBuilder() {
    return new AutoBuilder_AutoBuilderJsType_Builder(this);
  }

  @AutoBuilder
  @JsType
  public abstract static class Builder {
    protected Builder() {}

    public abstract Builder setField(int x);

    @JsMethod(name = "setField2")
    abstract Builder setWithJsMethod(int x);

    @JsIgnore
    public abstract Builder setIgnored(int x);

    public abstract AutoBuilderJsType build();
  }
}
