/*
 * Copyright 2022 Google Inc.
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
package javakotlininterop;

import static com.google.j2cl.integration.testing.Asserts.assertEquals;
import static com.google.j2cl.integration.testing.Asserts.assertTrue;
import static com.google.j2cl.integration.testing.TestUtils.getUndefined;
import static com.google.j2cl.integration.testing.TestUtils.isJvm;
import static javakotlininterop.KotlinClassKt.testJavaKotlinMixedHierarchyFromKotlinWithExplicitOverride;
import static javakotlininterop.KotlinClassKt.testJavaKotlinMixedHierarchyFromKotlinWithoutExplicitOverride;

import javakotlininterop.FromJava.AbstractConsumer;
import javakotlininterop.FromJava.Consumer;
import javakotlininterop.FromJava.TConsumer;

/** Test java calls kotlin interop */
public class Main {
  public static void main(String... args) {
    testTopLevelDeclarations();
    testClassMembers();
    testCompanionObject();
    testObjectDeclaration();
    testJavaKotlinMixedHierarchyFromJavaWithExplicitOverride();
    testJavaKotlinMixedHierarchyFromJavaWithoutExplicitOverride();
    testJavaKotlinMixedHierarchyFromKotlinWithExplicitOverride();
    testJavaKotlinMixedHierarchyFromKotlinWithoutExplicitOverride();
    testDefaultArguments();
    testDefaultArgumentsWithVarargs();
    testJsTypeClass();
    testJsProperties();
    testDataClass();
    testJsTypeDataClass();
    testJvmRecordDataClass();
    testJsTypeJvmRecordDataClass();
    testThrowsAnnotation();
  }

  private static void testTopLevelDeclarations() {
    assertEquals(0, KotlinClassKt.getTopLevelProperty());
    KotlinClassKt.setTopLevelProperty(10);
    assertEquals(10, KotlinClassKt.getTopLevelProperty());
    assertEquals(1, KotlinClassKt.topLevelFunction());
  }

  private static void testClassMembers() {
    KotlinClass ktClass = new KotlinClass();
    assertEquals(2, ktClass.getInstanceProperty());
    ktClass.setInstanceProperty(20);
    assertEquals(20, ktClass.getInstanceProperty());
    assertEquals(3, ktClass.instanceFunction());
  }

  private static void testCompanionObject() {
    assertEquals(1, WithCompanion.Companion.getNonJvmStaticProperty());
    assertEquals(2, WithCompanion.Companion.getJvmStaticProperty());
    assertEquals(2, WithCompanion.getJvmStaticProperty());
    assertEquals(3, WithCompanion.Companion.nonJvmStaticFunction());
    assertEquals(4, WithCompanion.Companion.jvmStaticFunction());
    assertEquals(4, WithCompanion.jvmStaticFunction());
    assertEquals(10, WithCompanion.CONSTANT);

    assertEquals(5, InterfaceWithCompanion.Companion.nonJvmStaticMethod());
    assertEquals(6, InterfaceWithCompanion.Companion.jvmStaticMethod());
    assertEquals(6, InterfaceWithCompanion.jvmStaticMethod());
  }

  private static void testObjectDeclaration() {
    assertEquals(1, KotlinObject.INSTANCE.getNonJvmStaticProperty());
    assertEquals(2, KotlinObject.getJvmStaticProperty());
    assertEquals(3, KotlinObject.INSTANCE.nonJvmStaticFunction());
    assertEquals(4, KotlinObject.jvmStaticFunction());
  }

  private static void testJavaKotlinMixedHierarchyFromJavaWithExplicitOverride() {
    assertEquals(
        "KotlinExtendsJavaTConsumerWithOverride.consume(int)",
        new KotlinExtendsJavaTConsumerWithOverride().consume(1));
    assertEquals(
        "KotlinExtendsJavaTConsumerWithOverride.consume(int)",
        new KotlinExtendsJavaTConsumerWithOverride().consume(Integer.valueOf(1)));

    TConsumer<Integer> t = new KotlinExtendsJavaTConsumerWithOverride();
    assertEquals("KotlinExtendsJavaTConsumerWithOverride.consume(int)", t.consume(1));
    assertEquals(
        "KotlinExtendsJavaTConsumerWithOverride.consume(int)", t.consume(Integer.valueOf(1)));

    // All the dispatches down here with primitive parameters will do boxing and call the
    // reference parameter version which is bridged in the class.
    AbstractConsumer<Integer> a = new KotlinExtendsJavaTConsumerWithOverride();
    assertEquals("KotlinExtendsJavaTConsumerWithOverride.consume(int)", a.consume(1));
    assertEquals(
        "KotlinExtendsJavaTConsumerWithOverride.consume(int)", a.consume(Integer.valueOf(1)));

    Consumer<Integer> c = new KotlinExtendsJavaTConsumerWithOverride();
    assertEquals("KotlinExtendsJavaTConsumerWithOverride.consume(int)", c.consume(1));
    assertEquals(
        "KotlinExtendsJavaTConsumerWithOverride.consume(int)", c.consume(Integer.valueOf(1)));
  }

  private static void testJavaKotlinMixedHierarchyFromJavaWithoutExplicitOverride() {
    assertEquals(
        "TConsumer.consume(int)", new KotlinExtendsJavaTConsumerWithoutOverride().consume(1));
    if (isJvm()) {
      // TODO(b/262430319): Decide what to do with the quirky kotlin semantics for overrides.

      // Note since the kotlin class did not implement the method the two super methods are not
      // bridged and both are preserved. In the J2CL model the subclass collapses the two methods
      // together.
      assertEquals(
          "TConsumer.consume(T)",
          new KotlinExtendsJavaTConsumerWithoutOverride().consume(Integer.valueOf(1)));
    }

    TConsumer<Integer> t = new KotlinExtendsJavaTConsumerWithoutOverride();
    assertEquals("TConsumer.consume(int)", t.consume(1));
    if (isJvm()) {
      // TODO(b/262430319): Decide what to do with the quirky kotlin semantics for overrides.

      // Note since the kotlin class did not implement the method the two super methods are not
      // bridged and both are preserved. In the J2CL model the subclass collapses the two methods
      // together.
      assertEquals("TConsumer.consume(T)", t.consume(Integer.valueOf(1)));

      AbstractConsumer<Integer> a = new KotlinExtendsJavaTConsumerWithoutOverride();
      assertEquals("TConsumer.consume(T)", a.consume(1));
      assertEquals("TConsumer.consume(T)", a.consume(Integer.valueOf(1)));

      Consumer<Integer> c = new KotlinExtendsJavaTConsumerWithoutOverride();
      assertEquals("TConsumer.consume(T)", c.consume(1));
      assertEquals("TConsumer.consume(T)", c.consume(Integer.valueOf(1)));
    }
  }

  private static class SubtypeWithParentDefaultArguments extends SuperTypeWithOptionalParams {
    SubtypeWithParentDefaultArguments() {
      super("overridden");
    }

    // The generated @JvmOverloads from the supertype are final and delegate to this.
    @Override
    public String openFunWithDefaults(String str) {
      return "overridden: " + super.openFunWithDefaults(str);
    }
  }

  private static void testDefaultArguments() {
    SuperTypeWithOptionalParams kotlinType;

    // TODO(b/433766093): Uncomment when we implicitly generate this constructor overload.
    // kotlinType = new SuperTypeWithOptionalParams();
    // assertEquals("defaulted", kotlinType.getX());

    kotlinType = new SuperTypeWithOptionalParams("foo");
    assertEquals("foo", kotlinType.getStr());

    kotlinType = new SuperTypeWithOptionalParams(getUndefined());
    assertEquals("null", kotlinType.getStr());

    // TODO(b/433768885): Uncomment when @JvmOverloads is supported.
    // assertEquals("defaulted", kotlinType.funWithDefaults());
    assertEquals("foo", kotlinType.funWithDefaults("foo"));
    assertEquals("null", kotlinType.funWithDefaults(getUndefined()));

    // TODO(b/433768885): Uncomment when @JvmOverloads is supported.
    // assertEquals("defaulted", kotlinType.openFunWithDefaults());
    assertEquals("foo", kotlinType.openFunWithDefaults("foo"));
    assertEquals("null", kotlinType.openFunWithDefaults(getUndefined()));

    SubtypeWithParentDefaultArguments javaType = new SubtypeWithParentDefaultArguments();
    assertEquals("overridden", javaType.getStr());

    // TODO(b/433768885): Uncomment when @JvmOverloads is supported.
    // assertEquals("defaulted", javaType.funWithDefaults());
    assertEquals("foo", javaType.funWithDefaults("foo"));
    assertEquals("null", javaType.funWithDefaults(getUndefined()));

    // TODO(b/433768885): Uncomment when @JvmOverloads is supported.
    // assertEquals("overridden: defaulted", javaType.openFunWithDefaults());
    assertEquals("overridden: foo", javaType.openFunWithDefaults("foo"));
    assertEquals("overridden: null", javaType.openFunWithDefaults(getUndefined()));
  }

  public static void testDefaultArgumentsWithVarargs() {
    assertEquals(new int[] {4, 5, 6}, KotlinOptionalVarargs.optionalVarargs(4, 5, 6));
    assertEquals(new int[] {4, 5, 6}, KotlinOptionalVarargs.optionalVarargs(new int[] {4, 5, 6}));

    // Since kotlin has optional after varargs here it generates a non-varargs API.
    assertEquals(
        new int[] {4, 5, 6, 20},
        KotlinOptionalVarargs.varargsWithTrailingOptional(new int[] {4, 5, 6}, 20));

    assertEquals(new int[] {20}, KotlinOptionalVarargs.varargsWithLeadingOptional(20));
    assertEquals(
        new int[] {20, 4, 5, 6}, KotlinOptionalVarargs.varargsWithLeadingOptional(20, 4, 5, 6));
    assertEquals(
        new int[] {20, 4, 5, 6},
        KotlinOptionalVarargs.varargsWithLeadingOptional(20, new int[] {4, 5, 6}));

    assertEquals(new int[] {20}, KotlinOptionalVarargs.optionalVarargsWithLeadingOptional(20));
    assertEquals(
        new int[] {20, 4, 5, 6},
        KotlinOptionalVarargs.optionalVarargsWithLeadingOptional(20, 4, 5, 6));
    assertEquals(
        new int[] {20, 4, 5, 6},
        KotlinOptionalVarargs.optionalVarargsWithLeadingOptional(20, new int[] {4, 5, 6}));
  }

  private static void testJsTypeClass() {
    JsTypeClass jsTypeClass = new JsTypeClass(1, "foo");
    // TODO(b/499370830): Uncomment when the bug is fixed.
    // assertEquals(1, jsTypeClass.getX());
    // assertEquals("foo", jsTypeClass.getY());
  }

  private static void testJsProperties() {
    ClassWithJsProperties classWithJsProperties = new ClassWithJsProperties();
    // TODO(b/598105416): Uncomment when the bug is fixed.
    // JsPropertiesKt.setTopLevelJsProperty(10);
    // assertEquals(10, JsPropertiesKt.getTopLevelJsProperty());
    // classWithJsProperties.setMutableProperty(20);
    // assertEquals(20, classWithJsProperties.getMutableProperty());
    // assertEquals(3, classWithJsProperties.getReadOnlyProperty());
    // classWithJsProperties.setPropertyWithJsName(40);
    // assertEquals(40, classWithJsProperties.getPropertyWithJsName());
    // ObjectWithJsProperty.INSTANCE.setObjectProperty(50);
    // assertEquals(50, ObjectWithJsProperty.INSTANCE.getObjectProperty());
    // MultifileFacade.setMultifileJsProperty(60);
    // assertEquals(60, MultifileFacade.getMultifileJsProperty());
  }

  private static void testDataClass() {
    DataClass data = new DataClass(2, "bar");
    assertEquals(2, data.getX());
    assertEquals("bar", data.getY());
    assertEquals(new DataClass(2, "bar"), data);
  }

  private static void testJsTypeDataClass() {
    JsTypeDataClass data = new JsTypeDataClass(2, "bar");
    // TODO(b/499370830): Uncomment when the bug is fixed.
    // assertEquals(2, data.getX());
    // assertEquals("bar", data.getY());
    assertEquals(new JsTypeDataClass(2, "bar"), data);
  }

  private static void testJvmRecordDataClass() {
    MyRecord record = new MyRecord(1, "foo");
    assertEquals(1, record.x());
    assertEquals("foo", record.y());
    assertEquals(new MyRecord(1, "foo"), record);
    assertTrue(record instanceof MyRecord(int i, String s) && s.equals("foo"));
  }

  private static void testJsTypeJvmRecordDataClass() {
    MyJsTypeRecord record = new MyJsTypeRecord(1, "foo");
    // TODO(b/499370830): Uncomment when the bug is fixed.
    // assertEquals(1, record.x());
    // assertEquals("foo", record.y());
  }

  private static void testThrowsAnnotation() {
    // These try/catch blocks only compile if the Kotlin functions declare the checked exception.
    boolean caught = false;
    try {
      KotlinClassKt.topLevelFunctionThrowingCheckedException();
    } catch (CheckedException e) {
      caught = true;
    }
    assertTrue(caught);

    caught = false;
    try {
      new KotlinClass().instanceFunctionThrowingCheckedException();
    } catch (CheckedException e) {
      caught = true;
    }
    assertTrue(caught);
  }
}
