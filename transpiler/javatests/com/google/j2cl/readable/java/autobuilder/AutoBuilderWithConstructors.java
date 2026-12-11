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

public final class AutoBuilderWithConstructors {
  public record Value(int x) {}

  public abstract static class SuperWithArg {
    SuperWithArg(int unused) {}
  }

  @AutoBuilder(ofClass = Value.class)
  public abstract static class EmptyConstructorBuilder {
    protected EmptyConstructorBuilder() {}

    // Intentionally matches the signature of AutoBuilder's generated copy constructor.
    protected EmptyConstructorBuilder(Value unused) {}

    protected EmptyConstructorBuilder(String... unused) {}

    public abstract EmptyConstructorBuilder setX(int x);

    public abstract Value build();

    public static EmptyConstructorBuilder builder() {
      return new AutoBuilder_AutoBuilderWithConstructors_EmptyConstructorBuilder();
    }

    public static EmptyConstructorBuilder builder(Value value) {
      return new AutoBuilder_AutoBuilderWithConstructors_EmptyConstructorBuilder(value);
    }
  }

  @AutoBuilder(ofClass = Value.class)
  public abstract static class NonEmptyConstructorBuilder {
    final int initializedField;

    NonEmptyConstructorBuilder() {
      initializedField = 42;
    }

    public abstract NonEmptyConstructorBuilder setX(int x);

    public abstract Value build();

    public static NonEmptyConstructorBuilder builder() {
      return new AutoBuilder_AutoBuilderWithConstructors_NonEmptyConstructorBuilder();
    }
  }

  @AutoBuilder(ofClass = Value.class)
  public abstract static class NonTrivialSuperBuilder extends SuperWithArg {
    NonTrivialSuperBuilder() {
      super(1);
    }

    public abstract NonTrivialSuperBuilder setX(int x);

    public abstract Value build();

    public static NonTrivialSuperBuilder builder() {
      return new AutoBuilder_AutoBuilderWithConstructors_NonTrivialSuperBuilder();
    }
  }

  @AutoBuilder(ofClass = Value.class)
  public abstract static class DelegatingConstructorBuilder {
    final int initializedField;

    DelegatingConstructorBuilder() {
      this(7);
    }

    DelegatingConstructorBuilder(int v) {
      initializedField = v;
    }

    public abstract DelegatingConstructorBuilder setX(int x);

    public abstract Value build();

    public static DelegatingConstructorBuilder builder() {
      return new AutoBuilder_AutoBuilderWithConstructors_DelegatingConstructorBuilder();
    }
  }
}
