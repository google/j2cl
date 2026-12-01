/*
 * Copyright 2023 Google Inc.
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
package nativeinjection

import com.google.j2cl.integration.testing.Asserts.assertEquals
import com.google.j2cl.integration.testing.Asserts.assertNull
import com.google.j2cl.integration.testing.Asserts.assertSame
import com.google.j2cl.integration.testing.Asserts.assertTrue
import javaemul.internal.annotations.Wasm
import jsinterop.annotations.JsConstructor
import jsinterop.annotations.JsMethod

fun main(vararg unused: String) {
  testNativeMethods()
  testNativeProperties()
  testNativeCodeRunsOnce()
  testMatchInJavaPackage()
  testMatchInSuperSourceRoot()
  testMatchByQualifiedName()
  testNativeCodeCallingMembers()
  testNativeMethodWithOtherExposedType()
  testNativeMembersInSuperclass()
  testNativeMemberImplementedByExposedMember()
  testLongAlias()
  testLoadTimeOnlyCode()
  testLoadTimeOnlyCodeFromUnreferencedClass()
}

private fun testNativeMethods() {
  assertTrue(NativeClass.nativeStaticMethod(2, 3) == "nativeStaticMethod5")

  val instance = NativeClass()
  assertTrue(instance.nativeInstanceMethod(1, 2) == "nativeInstanceMethod3")
}

private fun testNativeProperties() {
  assertEquals(42, NativeClass.getNativeStaticProperty())
  assertEquals("nativeInstanceProperty", NativeClass().getNativeInstanceProperty())
}

private fun testNativeCodeRunsOnce() {
  assertEquals(1, NativeClass.getNativeInitializationCount())
}

private fun testMatchInJavaPackage() {
  assertTrue(NativeClassSuper.nativeStaticMethod() == "nativeStaticMethodInSuper")
}

private fun testMatchInSuperSourceRoot() {
  assertTrue(NativeClassSuperJ2CL.nativeStaticMethod() == "nativeStaticMethodInSuperJ2CL")
}

private fun testMatchByQualifiedName() {
  assertEquals(1, QualifiedNativeMatch.getValue())
  assertEquals(1, QualifiedNativeMatch.InnerClass.getOtherValue())
}

private fun testNativeCodeCallingMembers() {
  assertEquals(11, NativeClass().callsInstanceMember())
  assertEquals(30, NativeClass.callsStaticMember(15))
  assertEquals(10, NativeClass.callsConstructor())
}

private fun testNativeMethodWithOtherExposedType() {
  assertSame(QualifiedNativeMatch, NativeClass.takesOtherType(QualifiedNativeMatch))
}

private fun testNativeMembersInSuperclass() {
  // In Wasm, does not have its own JavaScript constructor, so its instances use the JavaScript
  // prototype of NativeClass, which has the injected members.
  val subclassWithoutJsMembers: NativeClass = object : SubclassWithoutJsMembers() {}
  assertTrue(subclassWithoutJsMembers.nativeInstanceMethod(1, 2) == "nativeInstanceMethod3")
  assertEquals("nativeInstanceProperty", subclassWithoutJsMembers.getNativeInstanceProperty())
  assertEquals(11, subclassWithoutJsMembers.callsInstanceMember())

  // In Wasm, has its own JavaScript constructor whose prototype inherits the injected members from
  // the JavaScript prototype of NativeClass, skipping its direct superclass that does not have its
  // own.
  val subclassWithJsMembers = SubclassWithJsMembers()
  assertTrue(subclassWithJsMembers.nativeInstanceMethod(1, 2) == "nativeInstanceMethod3")
  assertEquals("nativeInstanceProperty", subclassWithJsMembers.getNativeInstanceProperty())
  // The injected member dispatches to the overriding member.
  assertEquals(21, subclassWithJsMembers.callsInstanceMember())
  assertEquals(30, subclassWithJsMembers.newInstanceMember())
}

// Abstract so that its JsConstructor is not exposed to JavaScript, which together with not
// declaring any JsMembers means that it does not have its own JavaScript constructor.
private abstract class SubclassWithoutJsMembers @JsConstructor constructor() : NativeClass()

private class SubclassWithJsMembers @JsConstructor constructor() : SubclassWithoutJsMembers() {
  override fun instanceMember(): Int = 20

  @JsMethod fun newInstanceMember(): Int = 30
}

@Wasm("nop") // Injected member implemented by exposed non-native member not supported in Wasm.
private fun testNativeMemberImplementedByExposedMember() {
  val value: Any = "value"
  assertEquals("implementedByExposedMember:value", NativeClass.implementedByExposedMember(value))
}

private fun testLongAlias() {
  assertEquals("nativeStaticMethodUsingLongAlias", NativeClass.nativeStaticMethodUsingLongAlias())
}

private fun testLoadTimeOnlyCode() {
  // Reference the type so that it is loaded along with its '.native.js' file.
  LoadTimeOnlyCode()
  assertEquals("initialized", getLoadTimeOnlyCodeValue())
}

@JsMethod(namespace = "nativeinjection.helper")
private external fun getLoadTimeOnlyCodeValue(): String

private fun testLoadTimeOnlyCodeFromUnreferencedClass() {
  // UnreferencedClass is never referenced, so its '.native.js' file is never executed.
  assertNull(getLoadTimeOnlyCodeFromUnreferencedClassValue())
}

@JsMethod(namespace = "nativeinjection.helper")
private external fun getLoadTimeOnlyCodeFromUnreferencedClassValue(): String?

/** Integration tests for native methods. */
class Main {

  /** Tests for not requiring .native.js for native JsMethod. */
  @JsMethod external fun test()
}
