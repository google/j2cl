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

import static com.google.j2cl.integration.testing.Asserts.assertEquals;
import static com.google.j2cl.integration.testing.Asserts.assertFalse;
import static com.google.j2cl.integration.testing.Asserts.assertNotNull;
import static com.google.j2cl.integration.testing.Asserts.assertNull;
import static com.google.j2cl.integration.testing.Asserts.assertTrue;
import static com.google.j2cl.integration.testing.Asserts.fail;
import static com.google.j2cl.integration.testing.TestUtils.isJavaScript;

import com.google.auto.value.AutoBuilder;
import java.util.Optional;
import javaemul.internal.annotations.Wasm;
import javax.annotation.Nullable;
import jsinterop.annotations.JsIgnore;
import jsinterop.annotations.JsMethod;
import jsinterop.annotations.JsPackage;
import jsinterop.annotations.JsType;

public class Main {

  public static void main(String... args) {
    testBasic();
    testComposite();
    testConstructors();
    testExtending();
    testImplementing();
    testInterface();
    testGenerics();
    testJsInterop();
    testClinit();
    testEmptyAutoBuilder();
    testUnusedType();
    testCrossLibrary();
    testTopLevelAutoBuilder();
  }

  private static void testComposite() {
    // Note that we created two copies of each class to increase variety and avoid potential
    // optimizations that wouldn't be applicable in real life.

    ComponentA componentA =
        ComponentA.builder()
            .setIntField(1)
            .setBooleanField(false)
            .setStringField("hello")
            .setDoubleField(42d)
            .build();
    assertEquals(1, componentA.intField());
    assertEquals(false, componentA.booleanField());
    assertEquals(42d, componentA.doubleField());
    assertEquals("hello", componentA.stringField());
    CompositeA compositeA =
        CompositeA.builder()
            .setIntField(10)
            .setBooleanField(true)
            .setStringField("world")
            .setDoubleField(100d)
            .setComponentField(componentA)
            .build();
    assertEquals(10, compositeA.intField());
    assertEquals(true, compositeA.booleanField());
    assertEquals("world", compositeA.stringField());
    assertEquals(100d, compositeA.doubleField());
    assertEquals(componentA, compositeA.componentField());
    assertEquals(componentA.hashCode(), compositeA.componentField().hashCode());
    assertNotNull(compositeA.toString());

    ComponentB componentB =
        ComponentB.builder()
            .setIntField(2)
            .setBooleanField(false)
            .setStringField("hello")
            .setDoubleField(43d)
            .build();
    assertEquals(2, componentB.intField());
    assertEquals(false, componentB.booleanField());
    assertEquals(43d, componentB.doubleField());
    assertEquals("hello", componentB.stringField());
    CompositeB compositeB =
        CompositeB.builder()
            .setIntField(11)
            .setBooleanField(true)
            .setStringField("world")
            .setDoubleField(101d)
            .setComponentField(componentB)
            .build();
    assertEquals(11, compositeB.intField());
    assertEquals(true, compositeB.booleanField());
    assertEquals("world", compositeB.stringField());
    assertEquals(101d, compositeB.doubleField());
    assertEquals(componentB, compositeB.componentField());
    assertEquals(componentB.hashCode(), compositeB.componentField().hashCode());
    assertNotNull(compositeB.toString());
  }

  public record Person(
      int id, boolean active, String name, @Nullable String nickname, Optional<String> tag) {
    static Builder builder() {
      return new AutoBuilder_Main_Person_Builder();
    }

    Builder toBuilder() {
      return new AutoBuilder_Main_Person_Builder(this);
    }

    @AutoBuilder
    abstract static class Builder {
      // Potential collision with AutoBuilder's generated `id` property field.
      private int id;
      private int initializedField = 42;

      int getUserId() {
        return id;
      }

      abstract Builder setId(int id);

      abstract Builder setActive(boolean active);

      abstract Builder setName(String name);

      abstract Builder setNickname(@Nullable String nickname);

      abstract Builder setTag(String tag);

      abstract Person autoBuild();

      Person build() {
        return autoBuild();
      }
    }
  }

  static String joinParts(String prefix, int number) {
    return prefix + ":" + number;
  }

  @AutoBuilder(callMethod = "joinParts")
  abstract static class JoinCaller {
    abstract JoinCaller setPrefix(String prefix);

    abstract JoinCaller setNumber(int number);

    abstract String call();

    static JoinCaller caller() {
      return new AutoBuilder_Main_JoinCaller();
    }
  }

  private static void testBasic() {
    Person.Builder builder = Person.builder().setId(1).setActive(true).setName("Alice");
    // User field `id` must remain distinct from AutoBuilder's generated `id` property field.
    assertEquals(0, builder.getUserId());
    Person p = builder.build();
    assertEquals(1, p.id());
    assertTrue(p.active());
    assertEquals("Alice", p.name());
    assertNull(p.nickname());
    assertFalse(p.tag().isPresent());

    Person p2 = p.toBuilder().setNickname("Ali").setTag("vip").build();
    assertEquals(1, p2.id());
    assertTrue(p2.active());
    assertEquals("Alice", p2.name());
    assertEquals("Ali", p2.nickname());
    assertEquals("vip", p2.tag().get());

    // Commenting out to avoid error for J2KT native.
    // assertThrows(IllegalStateException.class, () -> Person.builder().setId(1).build());
    // assertThrows(NullPointerException.class, () -> Person.builder().setName(null));

    assertEquals("item:3", JoinCaller.caller().setPrefix("item").setNumber(3).call());
  }

  public record Value(int x) {}

  abstract static class BaseBuilder<T> {
    final int baseField;

    BaseBuilder() {
      fail();
      baseField = 0;
    }

    BaseBuilder(int baseField) {
      this.baseField = baseField;
    }

    public abstract T build();
  }

  @AutoBuilder(ofClass = Value.class)
  abstract static class ExtendingBuilder extends BaseBuilder<Value> {
    ExtendingBuilder() {
      super(100);
    }

    abstract ExtendingBuilder setX(int x);

    @Override
    public abstract Value build();
  }

  private static void testExtending() {
    ExtendingBuilder builder = new AutoBuilder_Main_ExtendingBuilder();
    assertEquals(100, builder.baseField);
    BaseBuilder<Value> baseRef = builder.setX(7);
    assertEquals(7, baseRef.build().x());
  }

  interface ValueBuilderInterface {
    ValueBuilderInterface setX(int x);

    Value build();
  }

  @AutoBuilder(ofClass = Value.class)
  abstract static class ImplementingBuilder implements ValueBuilderInterface {
    @Override
    public abstract ImplementingBuilder setX(int x);

    @Override
    public abstract Value build();

    static ImplementingBuilder builder() {
      return new AutoBuilder_Main_ImplementingBuilder();
    }
  }

  private static void testImplementing() {
    ValueBuilderInterface builder = ImplementingBuilder.builder();
    assertEquals(19, builder.setX(19).build().x());
  }

  @AutoBuilder(ofClass = Value.class)
  interface InterfaceBuilder {
    InterfaceBuilder setX(int x);

    Value build();

    static InterfaceBuilder builder() {
      return new AutoBuilder_Main_InterfaceBuilder();
    }
  }

  private static void testInterface() {
    assertEquals(77, InterfaceBuilder.builder().setX(77).build().x());
  }

  public record GenericBox<T>(T item) {
    static <T> Builder<T> builder() {
      return new AutoBuilder_Main_GenericBox_Builder<>();
    }

    Builder<T> toBuilder() {
      return new AutoBuilder_Main_GenericBox_Builder<>(this);
    }

    @AutoBuilder
    abstract static class Builder<T> {
      abstract Builder<T> setItem(T item);

      abstract GenericBox<T> build();
    }
  }

  private static void testGenerics() {
    GenericBox<Integer> box = GenericBox.<Integer>builder().setItem(123).build();
    assertEquals(Integer.valueOf(123), box.item());
    GenericBox<Integer> box2 = box.toBuilder().setItem(456).build();
    assertEquals(Integer.valueOf(456), box2.item());
  }

  private static void testCrossLibrary() {
    AutoBuilderDependency dep = AutoBuilderDependency.builder().value(42).build();
    assertEquals(42, dep.value());
    assertEquals(43, dep.toBuilder().value(43).build().value());
  }

  private static void testTopLevelAutoBuilder() {
    Value v = TopLevelAutoBuilder.builder().setX(88).build();
    assertEquals(88, v.x());
    assertEquals(89, TopLevelAutoBuilder.builder(v).setX(89).build().x());
  }

  @AutoBuilder(ofClass = Value.class)
  abstract static class EmptyConstructorBuilder {
    protected EmptyConstructorBuilder() {}

    // Intentionally matches the signature of AutoBuilder's generated copy constructor.
    protected EmptyConstructorBuilder(Value unused) {}

    protected EmptyConstructorBuilder(String... unused) {}

    abstract EmptyConstructorBuilder setX(int x);

    abstract Value build();
  }

  @AutoBuilder(ofClass = Value.class)
  abstract static class NonEmptyConstructorBuilder {
    final int initializedField;

    NonEmptyConstructorBuilder() {
      initializedField = 42;
    }

    abstract NonEmptyConstructorBuilder setX(int x);

    abstract Value build();
  }

  @AutoBuilder(ofClass = Value.class)
  abstract static class DelegatingConstructorBuilder {
    final int initializedField;

    DelegatingConstructorBuilder() {
      this(7);
    }

    DelegatingConstructorBuilder(int v) {
      initializedField = v;
    }

    abstract DelegatingConstructorBuilder setX(int x);

    abstract Value build();
  }

  private static void testConstructors() {
    assertEquals(1, new AutoBuilder_Main_EmptyConstructorBuilder().setX(1).build().x());
    assertEquals(2, new AutoBuilder_Main_EmptyConstructorBuilder(new Value(2)).build().x());

    NonEmptyConstructorBuilder nonEmpty = new AutoBuilder_Main_NonEmptyConstructorBuilder();
    assertEquals(42, nonEmpty.initializedField);
    assertEquals(3, nonEmpty.setX(3).build().x());

    DelegatingConstructorBuilder delegating = new AutoBuilder_Main_DelegatingConstructorBuilder();
    assertEquals(7, delegating.initializedField);
    assertEquals(4, delegating.setX(4).build().x());
  }

  @JsType
  public record JsTypeValue(int field, int withJsMethod, int ignored) {}

  @AutoBuilder(ofClass = JsTypeValue.class)
  @JsType
  abstract static class JsTypeBuilder {
    protected JsTypeBuilder() {}

    public abstract JsTypeBuilder setField(int x);

    @JsMethod(name = "setField2")
    abstract JsTypeBuilder setWithJsMethod(int x);

    @JsIgnore
    public abstract JsTypeBuilder setIgnored(int x);

    public abstract JsTypeValue build();
  }

  @JsType(isNative = true, namespace = JsPackage.GLOBAL, name = "?")
  interface JsTypeBuilderAccessor {
    @Wasm("nop")
    JsTypeBuilderAccessor setField(int x);

    @Wasm("nop")
    JsTypeBuilderAccessor setField2(int x);

    @Wasm("nop")
    JsTypeValue build();
  }

  @Wasm("nop")
  private static void testJsInterop() {
    if (!isJavaScript()) {
      // Testing JsInterop.
      return;
    }

    JsTypeBuilder builder = new AutoBuilder_Main_JsTypeBuilder().setIgnored(3);
    JsTypeValue value =
        ((JsTypeBuilderAccessor) (Object) builder).setField(1).setField2(2).build();
    assertEquals(1, value.field());
    assertEquals(2, value.withJsMethod());
    assertEquals(3, value.ignored());
  }

  @AutoBuilder(ofClass = Value.class)
  abstract static class BuilderWithClinit {
    private static int field;

    static {
      field = 1;
    }

    int getField() {
      return field;
    }

    static int getStaticField() {
      return field;
    }

    abstract BuilderWithClinit setX(int x);

    abstract Value build();
  }

  private static void testClinit() {
    BuilderWithClinit builder = new AutoBuilder_Main_BuilderWithClinit();
    assertEquals(1, builder.getField());
    assertEquals(1, BuilderWithClinit.getStaticField());
    assertEquals(10, builder.setX(10).build().x());
  }

  static final class EmptyValue {}

  @AutoBuilder(ofClass = EmptyValue.class)
  abstract static class EmptyBuilder {
    abstract EmptyValue build();
  }

  private static void testEmptyAutoBuilder() {
    assertNotNull(new AutoBuilder_Main_EmptyBuilder().build());
  }

  @AutoBuilder(ofClass = ComponentA.class)
  abstract static class UnusedBuilder {
    abstract UnusedBuilder setIntField(int x);

    abstract UnusedBuilder setBooleanField(boolean x);

    abstract UnusedBuilder setStringField(String x);

    abstract UnusedBuilder setDoubleField(Double x);

    abstract ComponentA build();
  }

  private static void testUnusedType() {
    // Unused code to track/validate code removal with size tracking.
    boolean unusedResult = (new Object()) instanceof AutoBuilder_Main_UnusedBuilder;
  }
}
