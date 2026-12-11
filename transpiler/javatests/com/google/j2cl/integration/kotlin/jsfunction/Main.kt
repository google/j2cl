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
package jsfunction

import com.google.j2cl.integration.testing.Asserts.assertEquals
import com.google.j2cl.integration.testing.Asserts.assertFalse
import com.google.j2cl.integration.testing.Asserts.assertNotNull
import com.google.j2cl.integration.testing.Asserts.assertNull
import com.google.j2cl.integration.testing.Asserts.assertSame
import com.google.j2cl.integration.testing.Asserts.assertThrowsArrayStoreException
import com.google.j2cl.integration.testing.Asserts.assertThrowsClassCastException
import com.google.j2cl.integration.testing.Asserts.assertTrue
import com.google.j2cl.integration.testing.TestUtils.isWasm
import java.io.Serializable
import jsinterop.annotations.JsFunction
import jsinterop.annotations.JsMethod
import jsinterop.annotations.JsOverlay
import jsinterop.annotations.JsPackage
import jsinterop.annotations.JsProperty
import jsinterop.annotations.JsType
import kotlin.random.Random

fun main(vararg unused: String) {
  testJsFunctionOverlay()
  testJsFunctionWithOnlyStaticOverlayField()
  testSpecializedJsFunction()
  testParameterizedJsFunctionMethod()
  testJsFunctionWithObject()
  testInvokableJsFunction()
  testCast_crossCastJavaInstance()
  testCast_crossCastJsInstance()
  testCast_fromJsFunction()
  testCast_fromJsObject()
  testCast_inJava()
  testInstanceField()
  testInstanceOf_javaInstance()
  testInstanceOf_javaInstance_jsFunction()
  testInstanceOf_javaInstance_nativeType()
  testInstanceOf_jsFunction()
  testInstanceOf_jsObject()
  testJsFunctionAccess()
  testJsFunctionBasic_java()
  testJsFunctionBasic_javaAndJs()
  testJsFunctionBasic_js()
  testJsFunctionCallbackPattern()
  testJsFunctionCallFromAMember()
  testJsFunctionIdentity_java()
  testJsFunctionIdentity_js()
  // TODO(b/63941038): enable this test
  // testJsFunctionIdentity_ctor();
  testJsFunctionJs2Java()
  testJsFunctionProperty()
  testJsFunctionReferentialIntegrity()
  testJsFunctionSuccessiveCalls()
  testJsFunctionViaFunctionMethods()
  testGetClass()
  testSingleConcreteJsFunction()
  testJsFunctionWithVarArgs()
  testJsFunctionLambda()
  testJsFunctionMethodReference()
  testJsFunctionClassImplementation()
  testJsFunctionLambdaCapturingLocal()
  testJsFunctionLambdaReferencingStaticField()
  testJsFunctionArray()
  testJsFunctionCalls_autoboxing()
  testJsFunctionWithNativeType()
  testJsFunctionAsObject()
  testJsFunctionWithLong()
}

@JsFunction
internal fun interface Function<T> {
  fun apply(t: T?): T?

  @JsOverlay
  fun overlay(t: T?): Int {
    return f + if (apply(t) != null) 1 else 2
  }

  companion object {
    @JvmField // TODO(b/570022569): remove when JsInterop support Kotlin construct.
    @JsOverlay
    val f = 1

    @JsOverlay
    @JvmStatic // TODO(b/570022569): remove when JsInterop support Kotlin construct.
    fun staticOverlay(): Int {
      return 4
    }
  }
}

private fun testJsFunctionOverlay() {
  assertTrue(Function<Int> { t -> t }.overlay(10) == 2)
  assertTrue(Function<Any?> { t -> t }.overlay(null) == 3)
  assertTrue(Function.staticOverlay() == 4)
  assertTrue(Function.f == 1)
}

// Regression test for b/303321920: keep a static @JvmField overlay field as the only overlay
// member. Adding any overlay method would hide the bug.
@JsFunction
internal fun interface FunctionWithOnlyStaticOverlayField {
  fun call(): Int

  companion object {
    @JvmField @JsOverlay val f = 1
  }
}

private fun testJsFunctionWithOnlyStaticOverlayField() {
  assertTrue(FunctionWithOnlyStaticOverlayField { 2 }.call() == 2)
  assertTrue(FunctionWithOnlyStaticOverlayField.f == 1)
}

private fun testSpecializedJsFunction() {
  val stringConsumer = Consumer { s: String -> s + "!" }
  val anyConsumer: Consumer<Any> = stringConsumer as Consumer<Any>
  assertThrowsClassCastException({ anyConsumer.accept(Any()) }, String::class.java)
}

@JsFunction
internal fun interface Consumer<T> {
  fun accept(t: T)
}

@JsFunction
internal fun interface ParameterizedInterface<T> {
  fun f(t: T?): T?
}

fun <T> identity(t: T?): T? {
  return t
}

fun <T> nullFn(t: T?): T? {
  return null
}

private fun testParameterizedJsFunctionMethod() {
  open class A {
    open fun m(): String {
      return "HelloA"
    }
  }

  class B : A() {
    override fun m(): String {
      return "HelloB"
    }
  }

  var FALSE = false

  val parameterInterfaceFn: ParameterizedInterface<B>
  // Use a mutable global to make the kotlin frontend not know which method is actually passed so
  // that so the construct is actually materialized in the AST.
  if (FALSE) {
    parameterInterfaceFn = ParameterizedInterface<B>(::nullFn)
  } else {
    parameterInterfaceFn = ParameterizedInterface<B>(::identity)
  }
  A()
  assertEquals("HelloB", parameterInterfaceFn.f(B())!!.m())

  val stringJsFunction = ParameterizedInterface<String> { s -> s!!.lowercase() }
  assertEquals("hello", callParameterizedFunction(stringJsFunction, "HELLO"))

  val intJsFunction = ParameterizedInterface<Int> { i -> i!! + 1 }
  val intResult: Int = callParameterizedFunction(intJsFunction, 1)
  assertEquals(2, intResult)
}

@JsFunction
internal fun interface JsFunctionWithObject {
  fun f(o: Any?): Any?
}

private fun testJsFunctionWithObject() {
  val objectLambda = JsFunctionWithObject { o -> o }
  assertNull(callWithObject(objectLambda, null))
  val obj = Any()
  assertSame(obj, callWithObject(objectLambda, obj))
  assertEquals("hello", callWithObject(objectLambda, "hello"))
  val regExp = NativeRegExp("a")
  assertTrue(callWithObject(objectLambda, regExp) as NativeRegExp === regExp)

  val jsFunctionWithObject = createObjectIdentityFunction()
  assertNull(jsFunctionWithObject.f(null))
  assertSame(obj, jsFunctionWithObject.f(obj))
  assertEquals("hello", jsFunctionWithObject.f("hello"))
  assertTrue(jsFunctionWithObject.f(regExp) as NativeRegExp === regExp)
}

@JsFunction
fun interface InvokableFunction {
  operator fun invoke(a: Int): Int
}

fun testInvokableJsFunction() {
  val f: InvokableFunction = InvokableFunction { a: Int -> a + 1 }
  assertEquals(2, f(1))
}

@JsType(isNative = true, namespace = "test.foo")
interface ElementLikeNativeInterface {
  @JsProperty fun getTagName(): String
}

@JsType(isNative = true, name = "RegExp", namespace = JsPackage.GLOBAL)
private class NativeRegExp constructor(regEx: String) {
  external fun test(s: String): Boolean
}

@JsFunction
fun interface MyJsFunctionInterface {
  fun foo(a: Int): Int
}

@JsFunction
fun interface MyJsFunctionIdentityInterface {
  fun identity(): Any?
}

/** A JsFunction interface. */
@JsFunction
fun interface MyOtherJsFunctionInterface {
  fun bar(a: Int): Int
}

/** A functional interface annotated by JsFunction that is only referenced by instanceof. */
@JsFunction
fun interface MyJsFunctionWithOnlyInstanceofReference {
  fun foo(a: Int): Int
}

/** A concrete class that implements a JsFunction interface. */
class MyJsFunctionInterfaceImpl : MyJsFunctionInterface {
  @JvmField var publicField: Int = 10

  fun callFoo(a: Int): Int {
    // to prevent optimizations from inlining function foo.
    return 5 + foo(if (Random.Default.nextDouble() > -1.0) a else -a)
  }

  override fun foo(a: Int): Int = a + 1
}

@JsType(namespace = JsPackage.GLOBAL, name = "HTMLElement", isNative = true)
internal class HTMLElementConcreteNativeJsType {}

/** A class that has a field of JsFunction type, and a method that accepts JsFunction parameter. */
class MyClassAcceptsJsFunctionAsCallBack {

  private var callBack: MyJsFunctionInterface? = null

  fun setCallBack(callBack: MyJsFunctionInterface) {
    this.callBack = callBack
  }

  fun triggerCallBack(a: Int): Int = callBack!!.foo(a)
}

// separate java call and js calls into two tests to see if it works correctly.
private fun testJsFunctionBasic_js() {
  val jsFunctionInterface =
    object : MyJsFunctionInterface {
      override fun foo(a: Int): Int = a + 2
    }
  assertEquals(12, callAsFunction(jsFunctionInterface, 10))
}

private fun testJsFunctionBasic_java() {
  val jsFunctionInterface =
    object : MyJsFunctionInterface {
      override fun foo(a: Int): Int = a + 2
    }
  assertEquals(12, jsFunctionInterface.foo(10))
}

private fun testJsFunctionBasic_javaAndJs() {
  val jsFunctionInterface =
    object : MyJsFunctionInterface {
      override fun foo(a: Int): Int = a + 2
    }
  assertEquals(12, jsFunctionInterface.foo(10))
  assertEquals(13, callAsFunction(jsFunctionInterface, 11))
}

private fun testJsFunctionViaFunctionMethods() {
  val jsFunctionInterface =
    object : MyJsFunctionInterface {
      override fun foo(a: Int): Int = a + 2
    }
  assertEquals(12, callWithFunctionApply(jsFunctionInterface, 10))
  assertEquals(12, callWithFunctionCall(jsFunctionInterface, 10))
}

private fun testJsFunctionIdentity_js() {
  val id =
    object : MyJsFunctionIdentityInterface {
      override fun identity(): Any? = this
    }
  assertEquals(id, callAsFunctionNoArgument(id))
}

private fun testJsFunctionIdentity_java() {
  val id =
    object : MyJsFunctionIdentityInterface {
      override fun identity(): Any? = this
    }
  assertTrue((id == id.identity()))
}

private class MyJsFunctionIdentityInConstructor : MyJsFunctionIdentityInterface {

  var storedThis: MyJsFunctionIdentityInterface? = null

  constructor() {
    storedThis = this as MyJsFunctionIdentityInterface
  }

  override fun identity(): Any? = this
}

private fun testJsFunctionIdentity_ctor() {
  val id = MyJsFunctionIdentityInConstructor()
  assertTrue((id.storedThis == id.identity()))
}

private fun testJsFunctionAccess() {
  val intf =
    object : MyJsFunctionInterface {
      val publicField: Int = 0

      override fun foo(a: Int): Int = a
    }
  assertJsTypeDoesntHaveFields(intf, "foo")
  assertJsTypeDoesntHaveFields(intf, "publicField")
}

private fun testJsFunctionCallFromAMember() {
  val impl = MyJsFunctionInterfaceImpl()
  assertEquals(16, impl.callFoo(10))
}

private fun testJsFunctionJs2Java() {
  val intf: MyJsFunctionInterface = createMyJsFunction()
  assertEquals(10, intf.foo(10))
  assertNull(getNullFunction())
  assertNull(getUndefinedFunction())
}

private fun testJsFunctionSuccessiveCalls() {
  assertEquals(
    12,
    object : MyJsFunctionInterface {
        override fun foo(a: Int): Int = a + 2
      }
      .foo(10),
  )
  assertEquals(10, createMyJsFunction().foo(10))
}

private fun testJsFunctionCallbackPattern() {
  val c = MyClassAcceptsJsFunctionAsCallBack()
  c.setCallBack(createMyJsFunction())
  assertEquals(10, c.triggerCallBack(10))
}

private fun testJsFunctionReferentialIntegrity() {
  val intf: MyJsFunctionIdentityInterface = createReferentialFunction()
  assertEquals(intf, intf.identity())

  val fromJs = createMyJsFunction()
  val fromJs2 = passThrough(fromJs)
  assertSame(fromJs, fromJs2)
  assertTrue(isSameInJs(fromJs, fromJs2))

  val fromJsAsObject = createFunction() as MyJsFunctionInterface
  assertEquals(10, fromJsAsObject.foo(10))
  assertEquals(5, callMyJsFunction(fromJsAsObject, 5))
  val fromJsAsObject2 = passThroughAsObject(fromJsAsObject) as MyJsFunctionInterface
  assertSame(fromJsAsObject, fromJsAsObject2)
  assertTrue(isSameInJs(fromJsAsObject, fromJsAsObject2))

  val fromKotlin = MyJsFunctionInterface { a -> a + 20 }
  val fromKotlin2 = passThrough(fromKotlin)
  assertSame(fromKotlin, fromKotlin2)
  assertTrue(isSameInJs(fromKotlin, fromKotlin2))
}

private fun testCast_fromJsFunction() {
  val c1 = createFunction() as MyJsFunctionInterface
  assertEquals(10, c1.foo(10))
  val c2 = createFunction() as MyJsFunctionIdentityInterface
  assertNotNull(c2)
  val i = createFunction() as ElementLikeNativeInterface
  assertNotNull(i)
  assertThrowsClassCastException {
    val unused = createFunction() as MyJsFunctionInterfaceImpl
  }
}

private fun testCast_fromJsObject() {
  val obj = createObject() as ElementLikeNativeInterface
  assertNotNull(obj)
  assertThrowsClassCastException {
    val unused = createObject() as MyJsFunctionInterface
  }
  assertThrowsClassCastException {
    val unused = createObject() as MyJsFunctionInterfaceImpl
  }
  assertThrowsClassCastException {
    val unused = createObject() as MyJsFunctionIdentityInterface
  }
}

private fun testCast_inJava() {
  val o: Any = MyJsFunctionInterfaceImpl()
  val c1 = o as MyJsFunctionInterface
  assertEquals(11, c1.foo(10))
  val c2 = c1 as MyJsFunctionInterfaceImpl
  assertEquals(10, c2.publicField)
  assertEquals(11, c2.foo(10))
  val c3 = o as MyJsFunctionInterfaceImpl
  assertEquals(11, c3.foo(10))
  val c4 = o as MyJsFunctionIdentityInterface
  assertNotNull(c4)
  val c5 = o as ElementLikeNativeInterface
  assertNotNull(c5)
  assertThrowsClassCastException {
    val unused = o as HTMLElementConcreteNativeJsType
  }
}

private fun testCast_crossCastJavaInstance() {
  val o: Any = MyJsFunctionInterfaceImpl()
  assertEquals(11, (o as MyOtherJsFunctionInterface).bar(10))
  assertSame(o as MyJsFunctionInterface, o as MyOtherJsFunctionInterface)

  val fromKotlin = MyJsFunctionInterface { a -> a + 20 }
  assertEquals(30, crossCastFromJs(fromKotlin).bar(10))
}

private fun testCast_crossCastJsInstance() {
  val fromJs = createMyJsFunction()
  assertEquals(10, crossCastFromJs(fromJs).bar(10))
}

private fun testInstanceOf_jsFunction() {
  val o: Any = createFunction()
  assertTrue(o is MyJsFunctionInterface)
  assertTrue(o is MyJsFunctionIdentityInterface)
  assertTrue(o is MyJsFunctionWithOnlyInstanceofReference)
}

private fun testInstanceOf_jsObject() {
  val o: Any = createObject()
  assertFalse(o is MyJsFunctionInterface)
  assertFalse(o is MyJsFunctionIdentityInterface)
  assertFalse(o is MyJsFunctionWithOnlyInstanceofReference)
}

private fun testInstanceOf_javaInstance() {
  val o: Any = MyJsFunctionInterfaceImpl()
  assertTrue(o is MyJsFunctionInterface)
  val nullObject: Any? = null
  assertFalse(nullObject is MyJsFunctionInterface)
}

private fun testInstanceOf_javaInstance_jsFunction() {
  val o: Any = MyJsFunctionInterfaceImpl()
  assertTrue(o is MyJsFunctionIdentityInterface)
  assertTrue(o is MyJsFunctionWithOnlyInstanceofReference)
}

private fun testInstanceOf_javaInstance_nativeType() {
  val o: Any = MyJsFunctionInterfaceImpl()
  assertFalse(o is HTMLElementConcreteNativeJsType)
}

private fun testGetClass() {
  val jsfunctionImplementation =
    object : MyJsFunctionInterface {
      override fun foo(a: Int): Int = a
    }
  assertEquals(MyJsFunctionInterface::class.java, jsfunctionImplementation.javaClass)
  assertEquals(MyJsFunctionInterface::class.java, (jsfunctionImplementation as Any).javaClass)
  assertEquals(MyJsFunctionInterface::class.java, createMyJsFunction().javaClass)
  assertEquals(MyJsFunctionInterface::class.java, (createMyJsFunction() as Any).javaClass)
}

@JsFunction
internal fun interface JsFunctionInterfaceWithSingleImpl {
  fun m(): Int
}

internal class JsFunctionInterfaceSingleImpl : JsFunctionInterfaceWithSingleImpl {
  override fun m(): Int = 5
}

@JsMethod(namespace = "jsfunction.helper") private external fun createFunctionSingleImpl(): Any?

// Tests that a JsFunction interface with a single transpiled implementer don't get tightened so
// that JS implementers still work.
private fun testSingleConcreteJsFunction() {
  assertTrue(JsFunctionInterfaceSingleImpl() != JsFunctionInterfaceSingleImpl())
  assertSame(5, JsFunctionInterfaceSingleImpl().m())
  assertSame(3, (createFunctionSingleImpl() as JsFunctionInterfaceWithSingleImpl).m())
}

private fun testInstanceField() {
  val jsfunctionImplementation =
    object : MyJsFunctionInterface {
      val hello = Any().javaClass.name

      override fun foo(a: Int): Int = hello.length + a
    }
  assertEquals(Any::class.java.name.length + 4, jsfunctionImplementation.foo(4))
}

@JsFunction
fun interface JsFunctionInterface {
  fun m(): Any?
}

@JsMethod(namespace = "jsfunction.helper")
private external fun createFunctionThatReturnsThis(): JsFunctionInterface

private fun testJsFunctionProperty() {
  class JsFuncionProperty {
    @JsProperty val func: JsFunctionInterface = createFunctionThatReturnsThis()

    @JsProperty fun getF(): JsFunctionInterface = createFunctionThatReturnsThis()
  }

  val array = arrayOf(createFunctionThatReturnsThis())
  val instance = JsFuncionProperty()
  var funcInVar: JsFunctionInterface? = null

  // Field
  assertTrue(instance != instance.func.m())
  // Assert that "this" is bound to the same object regardless of whether the calls is made
  // directly or from variable.
  funcInVar = instance.func
  assertSame(funcInVar.m(), instance.func.m())

  // Getter
  assertTrue(instance != instance.getF().m())
  // Assert that "this" is bound to the same object regardless of whether the calls is made
  // directly or from variable.
  funcInVar = instance.getF()
  assertSame(funcInVar.m(), instance.getF().m())

  // Array Access
  assertTrue(array != array[0].m())
  // Assert that "this" is bound to the same object regardless of whether the calls is made
  // directly or from variable.
  funcInVar = array[0]
  assertSame(funcInVar.m(), array[0].m())

  // Parenthesized
  assertTrue(instance != (instance.func).m())
  // Assert that "this" is bound to the same object regardless of whether the calls is made
  // directly or from variable.
  funcInVar = instance.func
  assertSame(funcInVar.m(), (instance.func).m())

  // Conditional expression
  // Currently there is no way to write it in Java without parenthesis but the parenthesis might
  // be dropped in the future.
  assertTrue(instance != (if (instance != null) instance.func else instance.func).m())
  // Assert that "this" is bound to the same object regardless of whether the calls is made
  // directly or from variable.
  funcInVar = if (instance != null) instance.func else instance.func
  assertSame(funcInVar.m(), (if (instance != null) instance.func else instance.func).m())

  // Cast expression (repro for b/590640740)
  assertTrue(instance != (instance.func as JsFunctionInterface).m())
  assertSame(funcInVar.m(), (instance.func as JsFunctionInterface).m())
}

@JsFunction
fun interface JsFunctionWithVarargs {
  fun f(n: Int, vararg numbers: Int): Int
}

internal class JsFunctionWithVarargsOptimizable : JsFunctionWithVarargs {
  override fun f(n: Int, vararg numbers: Int): Int = numbers[n]
}

internal class JsFunctionWithVarargsNonOptimizable : JsFunctionWithVarargs {
  override fun f(n: Int, vararg numbers: Int): Int {
    accum = numbers[n]
    return accum
  }

  var accum: Int = 0
}

internal open class JsFunctionWithVarargsTestSuper {
  open fun m(): Int = 5
}

internal class JsFunctionWithVarargsTestSub : JsFunctionWithVarargsTestSuper() {
  var instanceField: Int = 5

  override fun m(): Int = 3

  fun test() {
    // Access through super
    assertEquals(8, JsFunctionWithVarargs { n, numbers -> numbers[n] + super.m() }.f(1, 1, 3))
    // Access through this (instanceField)
    assertEquals(8, JsFunctionWithVarargs { n, numbers -> numbers[n] + instanceField }.f(1, 1, 3))
  }
}

@JsFunction
private fun interface JsFunctionNativeVarargs {
  fun apply(vararg items: NativeRegExp): String
}

@JsFunction
private fun interface JsFunctionNativeVarargsWithPrefix {
  fun apply(first: NativeRegExp, vararg items: NativeRegExp): String
}

@JsFunction
private fun interface JsFunctionStringVarargs {
  fun join(vararg items: String?): String
}

@JsFunction
private fun interface JsFunctionObjectVarargs {
  fun describe(vararg items: Any?): String
}

private fun testJsFunctionWithVarArgs() {
  assertEquals(3, (JsFunctionWithVarargsOptimizable() as JsFunctionWithVarargs).f(1, 1, 3))
  assertEquals(3, (JsFunctionWithVarargsNonOptimizable() as JsFunctionWithVarargs).f(1, 1, 3))
  assertEquals(3, (JsFunctionWithVarargs { n, numbers -> numbers[n] }).f(1, 1, 3))
  // Kotlin doesn't allow expressing varargs in a lambda so this isn't representable.
  // assertEquals(3, ((JsFunctionWithVarargs) (int n, int... numbers) -> numbers[n]).f(1, 1, 3));
  assertEquals(3, JsFunctionWithVarargs { n: Int, numbers: IntArray -> numbers[n] }.f(1, 1, 3))

  JsFunctionWithVarargsTestSub().test()

  val a = NativeRegExp("a")
  val b = NativeRegExp("b")
  val c = NativeRegExp("c")

  val jsVarargs = createVarargsFunction()
  assertEquals("", jsVarargs.apply())
  assertEquals("a,b,c", jsVarargs.apply(a, b, c))
  assertEquals("a,b,c", jsVarargs.apply(*arrayOf(a, b, c)))

  val jsVarargsWithPrefix = createPrefixVarargsFunction()
  assertEquals("a:", jsVarargsWithPrefix.apply(a))
  assertEquals("a:b,c", jsVarargsWithPrefix.apply(a, b, c))
  assertEquals("a:b,c", jsVarargsWithPrefix.apply(a, *arrayOf(b, c)))

  val jsIntVarargs = createIntVarargsFunction()
  assertEquals(10, jsIntVarargs.f(10))
  assertEquals(16, jsIntVarargs.f(10, 1, 2, 3))
  assertEquals(19, jsIntVarargs.f(10, *intArrayOf(4, 5)))

  val jsStringVarargs = createStringVarargsFunction()
  assertEquals("", jsStringVarargs.join())
  assertEquals("x,null,y", jsStringVarargs.join("x", null, "y"))

  val jsObjectVarargs = createObjectVarargsFunction()
  assertEquals("0", jsObjectVarargs.describe())
  assertEquals("3:hi,2,null", jsObjectVarargs.describe("hi", 2.0, null))
}

private fun staticFooImpl(a: Int): Int = a + 11

private class InstanceFooHolder {
  fun instanceFooImpl(a: Int): Int = a + 12
}

private class MyJsFunctionWithConstructorImpl(val value: Int) : MyJsFunctionInterface {
  constructor() : this(1)

  override fun foo(a: Int): Int = a + value

  inner class InnerJsFunctionImpl : MyJsFunctionInterface {
    override fun foo(a: Int): Int = a + this@MyJsFunctionWithConstructorImpl.value + 1
  }
}

private class MyJsFunctionWithSuperConstructorImpl() : MyJsFunctionInterface {
  override fun foo(a: Int): Int = a + 100
}

private fun testJsFunctionLambda() {
  val jsFunctionInterface = MyJsFunctionInterface { a -> a + 2 }
  assertEquals(12, callMyJsFunction(jsFunctionInterface, 10))
  assertEquals(12, callAsFunction(jsFunctionInterface, 10))
  assertEquals(12, jsFunctionInterface.foo(10))
}

private fun testJsFunctionMethodReference() {
  val staticRef = MyJsFunctionInterface(::staticFooImpl)
  assertEquals(16, staticRef.foo(5))
  assertEquals(16, callMyJsFunction(staticRef, 5))
  assertEquals(16, callAsFunction(staticRef, 5))

  val instanceRef = MyJsFunctionInterface(InstanceFooHolder()::instanceFooImpl)
  assertEquals(17, instanceRef.foo(5))
  assertEquals(17, callMyJsFunction(instanceRef, 5))
  assertEquals(17, callAsFunction(instanceRef, 5))
}

private fun testJsFunctionClassImplementation() {
  val constructorInstance: MyJsFunctionInterface = MyJsFunctionWithConstructorImpl(1000)
  assertEquals(1005, constructorInstance.foo(5))
  assertEquals(1005, callMyJsFunction(constructorInstance, 5))

  val constructorInstanceOtherConstructor: MyJsFunctionInterface = MyJsFunctionWithConstructorImpl()
  assertEquals(6, constructorInstanceOtherConstructor.foo(5))
  assertEquals(6, callMyJsFunction(constructorInstanceOtherConstructor, 5))

  val innerJsFunction: MyJsFunctionInterface =
    MyJsFunctionWithConstructorImpl(1000).InnerJsFunctionImpl()
  assertEquals(1006, innerJsFunction.foo(5))
  assertEquals(1006, callMyJsFunction(innerJsFunction, 5))

  val withSuperConstructorInstance: MyJsFunctionInterface = MyJsFunctionWithSuperConstructorImpl()
  assertEquals(105, withSuperConstructorInstance.foo(5))
  assertEquals(105, callMyJsFunction(withSuperConstructorInstance, 5))
}

private fun testJsFunctionAsObject() {
  val strJsFunction: Any = ParameterizedInterface<String> { s -> s!! + "bar" }
  assertEquals("foobar", callAsFunctionWithString(strJsFunction, "foo"))

  val intJsFunction = MyJsFunctionInterface { a -> a + 20 }
  val intJsFunctionAsObject: Any = intJsFunction
  assertEquals(25, callAsFunction(intJsFunctionAsObject, 5))
  assertEquals(25, callMyJsFunction(intJsFunction, 5))
}

@JsFunction
private fun interface JsFunctionWithLong {
  fun f(l: Long): Long
}

private fun testJsFunctionWithLong() {
  val longLambda = JsFunctionWithLong { l -> l + 1L }
  assertEquals(1234567890123456790L, longLambda.f(1234567890123456789L))
  assertEquals(1234567890123456790L, callWithLong(longLambda, 1234567890123456789L))
  assertTrue(testDirectJsFunctionLongFromJs(longLambda))
}

private fun testJsFunctionLambdaCapturingLocal() {
  val local = 123

  val capturingJsFunction = MyJsFunctionInterface { a -> a + local }
  assertEquals(135, callAsFunction(capturingJsFunction, 12))
  assertEquals(135, capturingJsFunction.foo(12))

  val localString = "abc"

  val capturingParameterizedJsFunction = ParameterizedInterface<String> { a -> a + localString }
  assertEquals("bcaabc", capturingParameterizedJsFunction.f("bca"))
}

private var staticField = 10001

// A lambda that reads a static field captures nothing, so it exercises the non-capturing
// lowering path while still producing a value that is not a compile time constant.
private fun testJsFunctionLambdaReferencingStaticField() {
  val referencingStaticField = MyJsFunctionInterface { a -> a + staticField }
  assertEquals(10006, referencingStaticField.foo(5))
  assertEquals(10006, callMyJsFunction(referencingStaticField, 5))
}

@JsFunction
private fun interface SomeFunction {
  fun m(i: Int): Int
}

@JsFunction
private fun interface SomeOtherFunction {
  fun n(o: Any?, j: Int): Int
}

private class SomeFunctionImplementation : SomeFunction {
  override fun m(i: Int): Int = 0
}

@Suppress("UNCHECKED_CAST")
private fun testJsFunctionArray() {
  val functionArray: Array<MyJsFunctionInterface?> = arrayOfNulls(1)
  functionArray[0] = MyJsFunctionInterface { a -> a + 2 }

  assertThrowsArrayStoreException {
    val temp = functionArray as Array<Any?>
    // Storing anything other than a function throws.
    temp[0] = 1
  }

  val function2dArray: Array<Array<MyJsFunctionInterface?>> = arrayOf(functionArray)

  assertThrowsArrayStoreException {
    val temp = function2dArray as Array<Array<*>>
    // Trying to store an integer array as a JsFunction array throws.
    temp[0] = arrayOfNulls<Int>(1)
  }

  assertThrowsClassCastException {
    // Casting an integer array to a JsFunction array throws.
    val o: Any = arrayOfNulls<Int>(1)
    val temp = o as Array<JsFunctionInterface>
  }

  val someFunctionArray: Array<Any?> = arrayOfNulls<SomeFunction>(10) as Array<Any?>

  // @JsFunction arrays can contain any type of function.
  someFunctionArray[0] = createFunction()

  // @JsFunction arrays are interchangeable with each other.
  assertTrue(someFunctionArray.isArrayOf<SomeFunction>())
  assertTrue(someFunctionArray.isArrayOf<SomeOtherFunction>())
  // TODO(b/184675805): Enable for Wasm when array metadata is fully implemented.
  if (!isWasm()) {
    assertFalse(emptyArray<Any?>().isArrayOf<SomeOtherFunction>())
  }

  // @JsFunction arrays are subclasses of Object[] which are Serializable.
  assertTrue(someFunctionArray is Serializable)

  // @JsFunction arrays are interchangeable
  val someOtherFunctionArray = someFunctionArray as Array<SomeOtherFunction>

  someOtherFunctionArray[0] = { a, b -> 2 }
  // @JsFunction arrays accept any @JsFunction implementation.
  someFunctionArray[2] = SomeOtherFunction { a, b -> 2 }
  (someOtherFunctionArray as Array<Any?>)[0] = SomeFunctionImplementation()

  val someFunctionImplementationArray: Array<Any?> =
    arrayOfNulls<SomeFunctionImplementation>(1) as Array<Any?>

  // @JsFunction arrays variables can reference any function implementation implementation arrays,
  // whether its the declared @JsFunction interface or not.
  val aSomeFunctionArray = someFunctionImplementationArray as Array<SomeFunction>
  val aSomeOtherFunctionArray = someFunctionImplementationArray as Array<SomeOtherFunction>

  // @JsFunction implementation arrays can only contain particular functions.
  someFunctionImplementationArray[0] = SomeFunctionImplementation()

  // SomeFunctionImplementation[] arrays can only contain the specific JsFunction implementation.
  assertThrowsArrayStoreException {
    someFunctionImplementationArray[0] = SomeFunction { a -> a + 1 }
  }

  // @JsFunction arrays can only contain functions.
  assertThrowsArrayStoreException { someFunctionArray[1] = Any() }
}

private fun testJsFunctionCalls_autoboxing() {
  val fn: ParameterizedInterface<Int> = { arg -> arg!! + 1 }
  val result: Int = fn.f(100)!!
  assertEquals(101, result)
}

@JsFunction
private fun interface JsFunctionWithNativeType {
  fun f(regExp: NativeRegExp): NativeRegExp
}

@JsMethod(namespace = "jsfunction.helper")
private external fun callAsFunctionWithNativeType(
  fn: JsFunctionWithNativeType,
  arg: NativeRegExp,
): NativeRegExp

@JsMethod(namespace = "jsfunction.helper", name = "createFunction")
private external fun createJsFunctionWithNativeType(): JsFunctionWithNativeType

private fun testJsFunctionWithNativeType() {
  val regExp = NativeRegExp("a")
  assertTrue(
    (JsFunctionWithNativeType { a ->
        // Make a simple call to ensure the argument isn't just blindly being passed
        // and that proper conversions are taking place.
        a.test("a")
        a
      })
      .f(regExp) === regExp
  )

  val fn = JsFunctionWithNativeType { a -> a }
  assertTrue(callAsFunctionWithNativeType(fn, regExp) === regExp)

  val fnFromJs = createJsFunctionWithNativeType()
  assertTrue(fnFromJs.f(regExp) === regExp)
}

private fun assertJsTypeDoesntHaveFields(obj: Any?, vararg fields: String) {
  for (field in fields) {
    assertFalse("Field '" + field + "' should not be exported", hasField(obj, field))
  }
}

@JsMethod(namespace = "jsfunction.helper")
private external fun callAsFunctionNoArgument(fn: Any?): Any?

@JsMethod(namespace = "jsfunction.helper")
private external fun callAsFunction(fn: Any?, arg: Int): Int

@JsMethod(namespace = "jsfunction.helper", name = "callAsFunction")
private external fun callMyJsFunction(fn: MyJsFunctionInterface, arg: Int): Int

@JsMethod(namespace = "jsfunction.helper", name = "callAsFunction")
private external fun callAsFunctionWithString(fn: Any?, arg: String): String

@JsMethod(namespace = "jsfunction.helper", name = "callAsFunction")
private external fun callWithObject(fn: JsFunctionWithObject, arg: Any?): Any?

@JsMethod(namespace = "jsfunction.helper", name = "callAsFunction")
private external fun <T> callParameterizedFunction(fn: ParameterizedInterface<T>, arg: T): T

@JsMethod(namespace = "jsfunction.helper", name = "callAsFunction")
private external fun callWithLong(fn: JsFunctionWithLong, arg: Long): Long

@JsMethod(namespace = "jsfunction.helper")
private external fun testDirectJsFunctionLongFromJs(fn: JsFunctionWithLong): Boolean

@JsMethod(namespace = "jsfunction.helper")
private external fun passThrough(fn: MyJsFunctionInterface): MyJsFunctionInterface

@JsMethod(namespace = "jsfunction.helper", name = "passThrough")
private external fun passThroughAsObject(fn: Any?): Any?

@JsMethod(namespace = "jsfunction.helper", name = "passThrough")
private external fun crossCastFromJs(fn: MyJsFunctionInterface): MyOtherJsFunctionInterface

@JsMethod(namespace = "jsfunction.helper")
private external fun isSameInJs(fn1: MyJsFunctionInterface, fn2: MyJsFunctionInterface): Boolean

@JsMethod(namespace = "jsfunction.helper")
private external fun getNullFunction(): MyJsFunctionInterface?

@JsMethod(namespace = "jsfunction.helper")
private external fun getUndefinedFunction(): MyJsFunctionInterface?

@JsMethod(namespace = "jsfunction.helper", name = "createFunction")
private external fun createObjectIdentityFunction(): JsFunctionWithObject

@JsMethod(namespace = "jsfunction.helper")
private external fun callWithFunctionApply(fn: Any?, arg: Int): Int

@JsMethod(namespace = "jsfunction.helper")
private external fun callWithFunctionCall(fn: Any?, arg: Int): Int

@JsMethod(namespace = "jsfunction.helper")
private external fun createMyJsFunction(): MyJsFunctionInterface

@JsMethod(namespace = "jsfunction.helper")
private external fun createReferentialFunction(): MyJsFunctionIdentityInterface

@JsMethod(namespace = "jsfunction.helper") private external fun createFunction(): Any

@JsMethod(namespace = "jsfunction.helper")
private external fun createVarargsFunction(): JsFunctionNativeVarargs

@JsMethod(namespace = "jsfunction.helper")
private external fun createPrefixVarargsFunction(): JsFunctionNativeVarargsWithPrefix

@JsMethod(namespace = "jsfunction.helper")
private external fun createIntVarargsFunction(): JsFunctionWithVarargs

@JsMethod(namespace = "jsfunction.helper")
private external fun createStringVarargsFunction(): JsFunctionStringVarargs

@JsMethod(namespace = "jsfunction.helper")
private external fun createObjectVarargsFunction(): JsFunctionObjectVarargs

@JsMethod(namespace = "jsfunction.helper") private external fun createObject(): Any

@JsMethod(namespace = "jsfunction.helper")
private external fun hasField(o: Any?, fieldName: String): Boolean
