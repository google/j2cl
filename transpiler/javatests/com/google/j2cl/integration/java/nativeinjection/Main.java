/*
 * Copyright 2015 Google Inc.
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
package nativeinjection;

import static com.google.j2cl.integration.testing.Asserts.assertEquals;
import static com.google.j2cl.integration.testing.Asserts.assertNull;
import static com.google.j2cl.integration.testing.Asserts.assertSame;
import static com.google.j2cl.integration.testing.Asserts.assertTrue;

import javaemul.internal.annotations.Wasm;
import jsinterop.annotations.JsConstructor;
import jsinterop.annotations.JsMethod;

/**
 * Integration tests for native methods.
 */
public class Main {
  public static void main(String... args) {
    testNativeMethods();
    testNativeProperties();
    testNativeCodeRunsOnce();
    testMatchInJavaPackage();
    testMatchInSuperSourceRoot();
    testMatchByQualifiedName();
    testNativeCodeCallingMembers();
    testNativeMethodWithOtherExposedType();
    testNativeMembersInSuperclass();
    testNativeMemberImplementedByExposedMember();
    testLongAlias();
    testLoadTimeOnlyCode();
    testLoadTimeOnlyCodeFromUnreferencedClass();
  }

  private static void testNativeMethods() {
    assertTrue(NativeClass.nativeStaticMethod(2, 3).equals("nativeStaticMethod5"));

    NativeClass instance = new NativeClass();
    assertTrue(instance.nativeInstanceMethod(1, 2).equals("nativeInstanceMethod3"));
  }

  private static void testNativeProperties() {
    assertEquals(42, NativeClass.getNativeStaticProperty());
    assertEquals("nativeInstanceProperty", new NativeClass().getNativeInstanceProperty());
  }

  private static void testNativeCodeRunsOnce() {
    assertEquals(1, NativeClass.getNativeInitializationCount());
  }

  private static void testMatchInJavaPackage() {
    assertTrue(NativeClassSuper.nativeStaticMethod().equals("nativeStaticMethodInSuper"));
  }

  private static void testMatchInSuperSourceRoot() {
    assertTrue(NativeClassSuperJ2CL.nativeStaticMethod().equals("nativeStaticMethodInSuperJ2CL"));
  }

  private static void testMatchByQualifiedName() {
    assertEquals(1, QualifiedNativeMatch.getValue());
    assertEquals(1, QualifiedNativeMatch.InnerClass.getOtherValue());
  }

  private static void testNativeCodeCallingMembers() {
    assertEquals(11, new NativeClass().callsInstanceMember());
    assertEquals(30, NativeClass.callsStaticMember(15));
    assertEquals(10, NativeClass.callsConstructor());
  }

  private static void testNativeMethodWithOtherExposedType() {
    QualifiedNativeMatch value = new QualifiedNativeMatch();
    assertSame(value, NativeClass.takesOtherType(value));
  }

  private static void testNativeMembersInSuperclass() {
    // In Wasm, does not have its own JavaScript constructor, so its instances use the JavaScript
    // prototype of NativeClass, which has the injected members.
    NativeClass subclassWithoutJsMembers = new SubclassWithoutJsMembers() {};
    assertTrue(subclassWithoutJsMembers.nativeInstanceMethod(1, 2).equals("nativeInstanceMethod3"));
    assertEquals("nativeInstanceProperty", subclassWithoutJsMembers.getNativeInstanceProperty());
    assertEquals(11, subclassWithoutJsMembers.callsInstanceMember());

    // In Wasm, has its own JavaScript constructor whose prototype inherits the injected members
    // from the JavaScript prototype of NativeClass, skipping its direct superclass that does not
    // have its own.
    SubclassWithJsMembers subclassWithJsMembers = new SubclassWithJsMembers();
    assertTrue(subclassWithJsMembers.nativeInstanceMethod(1, 2).equals("nativeInstanceMethod3"));
    assertEquals("nativeInstanceProperty", subclassWithJsMembers.getNativeInstanceProperty());
    // The injected member dispatches to the overriding member.
    assertEquals(21, subclassWithJsMembers.callsInstanceMember());
    assertEquals(30, subclassWithJsMembers.newInstanceMember());
  }

  // Abstract so that its JsConstructor is not exposed to JavaScript, which together with not
  // declaring any JsMembers means that it does not have its own JavaScript constructor.
  private abstract static class SubclassWithoutJsMembers extends NativeClass {
    @JsConstructor
    public SubclassWithoutJsMembers() {}
  }

  private static class SubclassWithJsMembers extends SubclassWithoutJsMembers {
    @JsConstructor
    public SubclassWithJsMembers() {}

    @Override
    public int instanceMember() {
      return 20;
    }

    @JsMethod
    public int newInstanceMember() {
      return 30;
    }
  }

  @Wasm("nop") // Injected member implemented by exposed non-native member not supported in Wasm.
  private static void testNativeMemberImplementedByExposedMember() {
    Object value = "value";
    assertEquals("implementedByExposedMember:value", NativeClass.implementedByExposedMember(value));
  }

  private static void testLongAlias() {
    assertEquals(
        "nativeStaticMethodUsingLongAlias", NativeClass.nativeStaticMethodUsingLongAlias());
  }

  private static void testLoadTimeOnlyCode() {
    // Reference the type so that it is loaded along with its '.native.js' file.
    new LoadTimeOnlyCode();
    assertEquals("initialized", getLoadTimeOnlyCodeValue());
  }

  @JsMethod(namespace = "nativeinjection.helper")
  private static native String getLoadTimeOnlyCodeValue();

  @Wasm("nop")
  private static void testLoadTimeOnlyCodeFromUnreferencedClass() {
    // UnreferencedClass is never referenced, so its '.native.js' file is never executed.
    assertNull(getLoadTimeOnlyCodeFromUnreferencedClassValue());
  }

  @JsMethod(namespace = "nativeinjection.helper")
  private static native String getLoadTimeOnlyCodeFromUnreferencedClassValue();

  /**
   * Tests for not requiring .native.js for native JsMethod.
   */
  @JsMethod
  public native void test();
}
