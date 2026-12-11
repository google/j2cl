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
import java.util.Optional;
import javax.annotation.Nullable;
import jsinterop.annotations.JsNonNull;

public record SimpleAutoBuilder(
    int intField,
    boolean booleanField,
    String stringField,
    @Nullable Double nullableField,
    // Tests that OptimizeAutoValue supports several instance initializer blocks. In the
    // Java -> Kotlin (J2KT) -> JS pipeline, the generated builder has no primary constructor, so
    // each of its field initializers that is not a constant default value ends up in its own
    // instance initializer block. Here the builder initializes the fields of these two `Optional`
    // properties to `Optional.empty()`.
    Optional<String> optionalField,
    Optional<String> otherOptionalField) {

  public static Builder builder() {
    return new AutoBuilder_SimpleAutoBuilder_Builder();
  }

  public Builder toBuilder() {
    return new AutoBuilder_SimpleAutoBuilder_Builder(this);
  }

  @AutoBuilder
  public abstract static class Builder {
    // Potential collision with private field from AutoBuilder generated code.
    private int intField;

    // Demonstrate a mismatch of nullability in the type descriptors still works.
    private EmptyAutoBuilder.@JsNonNull Builder emptyBuilder =
        new AutoBuilder_EmptyAutoBuilder_Builder();

    public abstract Builder setIntField(int x);

    public abstract Builder setBooleanField(boolean x);

    public abstract Builder setStringField(String x);

    public abstract Builder setNullableField(@Nullable Double x);

    public abstract Builder setOptionalField(String x);

    public abstract Builder setOtherOptionalField(String x);

    abstract SimpleAutoBuilder autoBuild();

    public SimpleAutoBuilder build() {
      return autoBuild();
    }
  }
}
