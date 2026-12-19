/*
 * Copyright 2017 Google Inc.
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
package jstypevarargs

import com.google.j2cl.integration.testing.Asserts.assertEquals
import com.google.j2cl.integration.testing.Asserts.assertTrue
import jsinterop.annotations.JsFunction
import jsinterop.annotations.JsMethod
import jsinterop.annotations.JsOptional
import jsinterop.annotations.JsPackage.GLOBAL
import jsinterop.annotations.JsType

fun main(vararg args: String) {
  testInstanceMethodFirst()
  testInstanceMethodNotFirst()
  testStaticMethodFirst()
  testStaticMethodNotFirst()
  testJsFunction()
  testSideEffect()
  testSuperMethodCall()
  // This test doesn't make sense in Kotlin as arrays cannot be pass in place of varargs. Instead
  // they need to be explicitly spread, which cannot be applied to nullable types.
  // testCallVarargsWithNull()
  testUnboxedType()
  testVarargsBridges()
  testVarargsInterface()
  testVarargsConstructor()
  testJsOptionalBeforeVarargs()
  testOverloadedNativeVarargs()
  testNativeArrayVarargs()
  testNativeVarargsComponentTypes()
  QualifiedSuperMethodCall.test()
}

@JsFunction
fun interface Function {
  fun f1(i: Int, vararg args: Varargs?): Int
}

class AFunction : Function {
  override fun f1(i: Int, vararg args: Varargs?): Int {
    if (i >= args.size) {
      return -1
    }
    return args[i]?.field ?: -1
  }
}

open class Varargs {
  internal var field: Int

  constructor(f: Int) {
    this.field = f
  }

  fun sideEffect(a: Int): Varargs {
    this.field += a
    return this
  }

  companion object {
    // varargs of unboxed type.
    @JsMethod
    @JvmStatic
    fun sumAndMultiply(multiplier: Double, vararg numbers: Double): Double {
      var result = 0.0
      for (d in numbers) {
        result += d
      }
      result *= multiplier
      return result
    }

    // static JsMethod, with varargs that is not the first parameter.
    @JsMethod
    @JvmStatic
    fun f1(m: Int, vararg numbers: Int): Int {
      var result = 0
      for (n in numbers) {
        result += n
      }
      result *= m
      return result
    }

    // static JsMethod, with varargs that is the first parameter.
    @JsMethod
    @JvmStatic
    fun f2(vararg numbers: Int): Int {
      var result = 0
      for (n in numbers) {
        result += n
      }
      result *= 100
      return result
    }

    @JsMethod @JvmStatic fun <T> generics(vararg elements: T): T = elements[0]

    @JsMethod
    @JvmStatic
    fun optional(@JsOptional s: String?, vararg numbers: Int): String = "$s:${f2(*numbers)}"
  }

  // instance JsMethod, with varargs that is not the first parameter.
  @JsMethod
  fun f3(m: Int, vararg numbers: Int): Int {
    var result = 0
    for (n in numbers) {
      result += n
    }
    result += field
    result *= m
    return result
  }

  // instance JsMethod, with varargs that is the first parameter.
  @JsMethod
  fun f4(vararg numbers: Int): Int {
    var result = 0
    for (n in numbers) {
      result += n
    }
    result += field
    result *= 100
    return result
  }
}

class SubMain(x: Int, y: Int) : Varargs(x + y) {
  // multiple arguments.
  fun test1(): Int = super.f3(10, 1, 2)

  // no argument for varargs.
  fun test2(): Int = super.f3(10)

  // array literal for varargs.
  fun test3(): Int = super.f3(10, *intArrayOf(1, 2))

  // empty array literal for varargs.
  fun test4(): Int = super.f3(10, *intArrayOf())

  // array object for varargs.
  fun test5(): Int {
    val ints = intArrayOf(1, 2)
    return super.f3(10, *ints)
  }
}

fun testUnboxedType() {
  // multiple arguments.
  assertTrue(Varargs.sumAndMultiply(10.0, 1.0, 2.0) == 30.0)
  assertTrue(Varargs.Companion.sumAndMultiply(10.0, 1.0, 2.0) == 30.0)
  // no argument for varargs.
  assertTrue(Varargs.sumAndMultiply(10.0) == 0.0)
  assertTrue(Varargs.Companion.sumAndMultiply(10.0) == 0.0)
  // array literal for varargs.
  assertTrue(Varargs.sumAndMultiply(10.0, *doubleArrayOf(1.0, 2.0)) == 30.0)
  assertTrue(Varargs.Companion.sumAndMultiply(10.0, *doubleArrayOf(1.0, 2.0)) == 30.0)
  // empty array literal for varargs.
  assertTrue(Varargs.sumAndMultiply(10.0, *doubleArrayOf()) == 0.0)
  assertTrue(Varargs.Companion.sumAndMultiply(10.0, *doubleArrayOf()) == 0.0)
  // array object for varargs.
  val ds = doubleArrayOf(1.0, 2.2)
  assertTrue(Varargs.sumAndMultiply(10.0, *ds) == 32.0)
  assertTrue(Varargs.Companion.sumAndMultiply(10.0, *ds) == 32.0)
  // call by JS.
  assertTrue(callSumAndMultiply() == 30.0)
}

fun testStaticMethodNotFirst() {
  // multiple arguments.
  assertTrue(Varargs.f1(10, 1, 2) == 30)
  assertTrue(Varargs.Companion.f1(10, 1, 2) == 30)
  // no argument for varargs.
  assertTrue(Varargs.f1(10) == 0)
  assertTrue(Varargs.Companion.f1(10) == 0)
  // array literal for varargs.
  assertTrue(Varargs.f1(10, *intArrayOf(1, 2)) == 30)
  assertTrue(Varargs.Companion.f1(10, *intArrayOf(1, 2)) == 30)
  // empty array literal for varargs.
  assertTrue(Varargs.f1(10, *intArrayOf()) == 0)
  assertTrue(Varargs.Companion.f1(10, *intArrayOf()) == 0)
  // array object for varargs.
  val ints = intArrayOf(1, 2)
  assertTrue(Varargs.f1(10, *ints) == 30)
  assertTrue(Varargs.Companion.f1(10, *ints) == 30)
  // call by JS.
  assertTrue(callF1() == 30)
}

fun testStaticMethodFirst() {
  // multiple arguments.
  assertTrue(Varargs.f2(1, 2) == 300)
  assertTrue(Varargs.Companion.f2(1, 2) == 300)
  // no argument for varargs.
  assertTrue(Varargs.f2() == 0)
  assertTrue(Varargs.Companion.f2() == 0)
  // array literal for varargs.
  assertTrue(Varargs.f2(*intArrayOf(1, 2)) == 300)
  assertTrue(Varargs.Companion.f2(*intArrayOf(1, 2)) == 300)
  // empty array literal for varargs.
  assertTrue(Varargs.f2(*intArrayOf()) == 0)
  assertTrue(Varargs.Companion.f2(*intArrayOf()) == 0)
  // array object for varargs.
  val ints = intArrayOf(1, 2)
  assertTrue(Varargs.f2(*ints) == 300)
  assertTrue(Varargs.Companion.f2(*ints) == 300)
  // call by JS.
  assertTrue(callF2() == 300)
  assertTrue(1 == Varargs.generics(1, 2))
  assertTrue("abc".equals(Varargs.Companion.generics("abc", "def")))
}

fun testInstanceMethodNotFirst() {
  val m = Varargs(1)
  // multiple arguments.
  assertTrue(m.f3(10, 1, 2) == 40)
  // no argument for varargs.
  assertTrue(m.f3(10) == 10)
  // array literal for varargs.
  assertTrue(m.f3(10, *intArrayOf(1, 2)) == 40)
  // empty array literal for varargs.
  assertTrue(m.f3(10, *intArrayOf()) == 10)
  // array object for varargs.
  val ints = intArrayOf(1, 2)
  assertTrue(m.f3(10, *ints) == 40)
  // call by JS.
  assertTrue(callF3(m) == 40)
}

fun testInstanceMethodFirst() {
  val m = Varargs(1)
  // multiple arguments.
  assertTrue(m.f4(1, 2) == 400)
  // no argument for varargs.
  assertTrue(m.f4() == 100)
  // array literal for varargs.
  assertTrue(m.f4(*intArrayOf(1, 2)) == 400)
  // empty array literal for varargs.
  assertTrue(m.f4(*intArrayOf()) == 100)
  // array object for varargs.
  val ints = intArrayOf(1, 2)
  assertTrue(m.f4(*ints) == 400)
  // call by JS.
  assertTrue(callF4(m) == 400)
}

fun testJsFunction() {
  val a = AFunction()
  val m1 = Varargs(12)
  val m2 = Varargs(34)
  // multiple arguments.
  assertTrue(a.f1(1, m1, m2) == 34)
  // no argument for varargs.
  assertTrue(a.f1(1) == -1)
  // array literal for varargs.
  assertTrue(a.f1(0, *arrayOf(m1, m2)) == 12)
  // empty array literal for varargs.
  assertTrue(a.f1(0, *emptyArray<Varargs>()) == -1)
  // array object for varargs.
  val os = arrayOf(m1, m2)
  assertTrue(a.f1(1, *os) == 34)
  // call by JS
  assertTrue(callJsFunction(a) == -1)
  assertEquals(34, callJsFunctionWithArgs(a, m1, m2))
}

fun testSideEffect() {
  val m = Varargs(10)
  assertTrue(m.field == 10)
  val ints = intArrayOf(1, 2)
  m.sideEffect(5).f3(10, *ints)
  assertTrue(m.field == 15)
}

fun testSuperMethodCall() {
  val sm = SubMain(1, 0)
  assertTrue(sm.test1() == 40)
  assertTrue(sm.test2() == 10)
  assertTrue(sm.test3() == 40)
  assertTrue(sm.test4() == 10)
  assertTrue(sm.test5() == 40)
}

@JsMethod private fun count(vararg strings: String): Int = strings.size

// This test doesn't make sense in Kotlin as arrays cannot be pass in place of varargs. Instead they
// need to be explicitly spread, which cannot be applied to nullable types.
// fun testCallVarargsWithNull() {
//   assertTrue(count("Hello") == 1)
//   try {
//     val strings: Array<String>? = null
//     assertTrue(count(*strings) == 0)
//     assertTrue(false)
//   } catch (expected: Exception) {
//     return
//   }
//   assertTrue(false)
// }

private open class IntegerSummarizer {
  fun summarize(vararg values: Int?): Int {
    var sum = 0
    for (value in values) {
      sum += value!!
    }
    return sum
  }
}

interface Summarizer<T> {
  @JsMethod fun summarize(vararg values: T): Int
}

private class SummarizerImplementor : IntegerSummarizer(), Summarizer<Int?> {}

fun testBridgeWithVarargs() {
  assertEquals(6, SummarizerImplementor().summarize(1, 2, 3))
  val rawSummarizer: Summarizer<Int?> = SummarizerImplementor()
  // Simulate a call from JS with an untyped array.
  assertEquals(6, rawSummarizer.summarize(1, 2, 3))
}

interface VarargsBridges<T, S> {
  @JsMethod fun arrayOverriddenByVarargs(values: Array<out T>): String

  @JsMethod fun varargsOverriddenByArray(vararg values: T): String

  @JsMethod fun genericOverriddenByVarargs(values: S): String
}

private class VarargsBridgesImpl : VarargsBridges<String, Array<out String>> {
  override fun arrayOverriddenByVarargs(vararg values: String): String =
    values[0] + ":" + values.size

  override fun varargsOverriddenByArray(values: Array<out String>): String =
    values[0] + ":" + values.size

  override fun genericOverriddenByVarargs(vararg values: String): String =
    values[0] + ":" + values.size
}

fun testVarargsBridges() {
  val bridges: VarargsBridges<String, Array<out String>> = VarargsBridgesImpl()
  assertEquals("a:2", bridges.arrayOverriddenByVarargs(arrayOf("a", "b")))
  assertEquals("a:2", bridges.varargsOverriddenByArray("a", "b"))
  assertEquals("a:2", bridges.genericOverriddenByVarargs(arrayOf("a", "b")))
  assertEquals("a:2", callVarargsOverriddenByArray(bridges))
}

@JsType
fun interface VarargsInterface {
  fun f2(vararg numbers: Int): Int
}

fun testVarargsInterface() {
  val anonymous: VarargsInterface =
    object : VarargsInterface {
      override fun f2(vararg numbers: Int): Int = Varargs.f2(*numbers)
    }
  // call by JS on types that own a JS prototype but are not exported (lambda implementors are
  // anonymous classes).
  assertTrue(callVarargsInterface(anonymous) == 300)
  assertTrue(callVarargsInterface { numbers -> Varargs.f2(*numbers) } == 300)
}

@JsType
class VarargsCtor(m: Int, vararg numbers: Int) {
  @JvmField var value: Int = Varargs.f1(m, *numbers)

  @JsType
  inner class Inner(vararg numbers: Int) {
    @JvmField var value: Int = this@VarargsCtor.value + Varargs.f2(*numbers)
  }
}

fun testVarargsConstructor() {
  // call by JS.
  assertTrue(callVarargsCtor() == 30)
  assertTrue(callVarargsCtorViaInstance() == 30)
  assertTrue(callInnerVarargsCtor(VarargsCtor(1)) == 300)
}

fun testJsOptionalBeforeVarargs() {
  // call by JS.
  assertEquals("null:0", callOptional())
  assertEquals("null:300", callOptionalUndefined())
}

@JsMethod(namespace = "jstypevarargs.helper") private external fun callSumAndMultiply(): Double

@JsMethod(namespace = "jstypevarargs.helper") private external fun callF1(): Int

@JsMethod(namespace = "jstypevarargs.helper") private external fun callF2(): Int

@JsMethod(namespace = "jstypevarargs.helper") private external fun callF3(m: Varargs): Int

@JsMethod(namespace = "jstypevarargs.helper") private external fun callF4(m: Varargs): Int

@JsMethod(namespace = "jstypevarargs.helper") private external fun callJsFunction(a: AFunction): Int

@JsMethod(namespace = "jstypevarargs.helper")
private external fun callJsFunctionWithArgs(a: AFunction, m1: Varargs, m2: Varargs): Int

@JsMethod(namespace = "jstypevarargs.helper")
private external fun callVarargsOverriddenByArray(bridges: VarargsBridges<*, *>): String

@JsMethod(namespace = "jstypevarargs.helper")
private external fun callVarargsInterface(i: VarargsInterface): Int

@JsMethod(namespace = "jstypevarargs.helper") private external fun callVarargsCtor(): Int

@JsMethod(namespace = "jstypevarargs.helper") private external fun callVarargsCtorViaInstance(): Int

@JsMethod(namespace = "jstypevarargs.helper")
private external fun callInnerVarargsCtor(outer: VarargsCtor): Int

@JsMethod(namespace = "jstypevarargs.helper") private external fun callOptional(): String

@JsMethod(namespace = "jstypevarargs.helper") private external fun callOptionalUndefined(): String

@JsType(isNative = true, namespace = GLOBAL, name = "Object") private class NativeObj

@JsMethod(namespace = "jstypevarargs.helper", name = "countArgs")
private external fun countArgs(a: NativeObj): Int

@JsMethod(namespace = "jstypevarargs.helper", name = "countArgs")
private external fun countArgs(vararg values: NativeObj): Int

@JsMethod(namespace = "jstypevarargs.helper", name = "countArgs")
private external fun countArgs(prefix: Int, vararg rest: NativeObj): Int

private fun testOverloadedNativeVarargs() {
  val o = NativeObj()
  assertEquals(1, countArgs(o))
  assertEquals(3, countArgs(o, o, o))
  assertEquals(3, countArgs(42, o, o))
}

@JsMethod(namespace = "jstypevarargs.helper", name = "describeArgs")
private external fun describeNativeArrayArgs(vararg arrays: Array<NativeObj>): String

@JsMethod(namespace = "jstypevarargs.helper", name = "describeArgs")
private external fun describeObjectArgs(vararg values: Any?): String

@JsMethod(namespace = "jstypevarargs.helper", name = "describeArgs")
private external fun <T> describeGenericArgs(vararg values: T): String

private fun testNativeArrayVarargs() {
  val o = NativeObj()
  val one = arrayOf(o)
  val two = arrayOf(o, o)
  // Native arrays passed to a varargs of native arrays are elements.
  assertEquals("array:1,array:2", describeNativeArrayArgs(one, two))
  assertEquals("array:2", describeNativeArrayArgs(two))
  // A spread array of native arrays is the varargs array.
  assertEquals("array:1,array:2", describeNativeArrayArgs(*arrayOf(one, two)))
  // A native array is the varargs array only when spread.
  assertEquals("value,value", describeObjectArgs(*two))
  assertEquals("value,value", describeObjectArgs(*arrayOfNulls<NativeObj>(2)))
  assertEquals("", describeObjectArgs(*emptyArray<NativeObj>()))
  assertEquals("array:2,value", describeObjectArgs(two, o))
  assertEquals("array:2", describeObjectArgs(two))
  // The same applies when the component type is a type variable.
  assertEquals("array:1,array:2", describeGenericArgs(one, two))
  assertEquals("array:2", describeGenericArgs(two))
  assertEquals("value,value", describeGenericArgs(*two))
  assertEquals("", describeGenericArgs<NativeObj>())
}

@JsMethod(namespace = "jstypevarargs.helper")
private external fun sumNativeInts(vararg values: Int): Int

@JsMethod(namespace = "jstypevarargs.helper")
private external fun sumNativeDoubles(vararg values: Double): Double

@JsMethod(namespace = "jstypevarargs.helper")
private external fun sumNativeLongs(vararg values: Long): Long

@JsMethod(namespace = "jstypevarargs.helper")
private external fun countNativeTrues(vararg values: Boolean): Int

@JsMethod(namespace = "jstypevarargs.helper")
private external fun joinNativeStrings(vararg values: String?): String

@JsMethod(namespace = "jstypevarargs.helper")
private external fun countNativeObjects(vararg values: Any?): Int

@JsMethod(namespace = "jstypevarargs.helper", name = "sumNativeInts")
private external fun sumNativeBytes(vararg values: Byte): Int

@JsMethod(namespace = "jstypevarargs.helper", name = "sumNativeInts")
private external fun sumNativeShorts(vararg values: Short): Int

@JsMethod(namespace = "jstypevarargs.helper", name = "sumNativeInts")
private external fun sumNativeChars(vararg values: Char): Int

@JsMethod(namespace = "jstypevarargs.helper", name = "sumNativeDoubles")
private external fun sumNativeFloats(vararg values: Float): Double

@JsFunction
fun interface IntSupplier {
  fun get(): Int
}

@JsMethod(namespace = "jstypevarargs.helper")
private external fun sumNativeFunctions(vararg functions: IntSupplier): Int

private fun testNativeVarargsComponentTypes() {
  assertEquals(0, sumNativeInts())
  assertEquals(6, sumNativeInts(1, 2, 3))
  assertEquals(9, sumNativeInts(*intArrayOf(4, 5)))
  assertEquals(4.5, sumNativeDoubles(1.5, 3.0))
  assertEquals(3000000000000L, sumNativeLongs(1000000000000L, 2000000000000L))
  assertEquals(2, countNativeTrues(true, false, true))
  assertEquals("a,null,b", joinNativeStrings("a", null, "b"))
  assertEquals(4, countNativeObjects("x", 1.0, Varargs(5), null))
  // Narrow primitives are widened, preserving the sign of bytes and shorts but not of chars.
  assertEquals(-1, sumNativeBytes(1, -2))
  assertEquals(-1, sumNativeShorts(1000, -1001))
  assertEquals(65632, sumNativeChars('\uffff', 'a'))
  assertEquals(3.75, sumNativeFloats(1.5f, 2.25f))
  assertEquals(7, sumNativeFunctions(IntSupplier { 3 }, IntSupplier { 4 }))
  // A null varargs array cannot be tested in Kotlin since a nullable array cannot be spread.
}
