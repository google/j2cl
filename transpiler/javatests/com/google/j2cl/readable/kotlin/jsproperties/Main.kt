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
package jsproperties

import jsinterop.annotations.JsPackage
import jsinterop.annotations.JsProperty

var f: Int = 0

@JsProperty var g: Int = 10

@JsProperty
fun getA(): Int {
  return f + 1
}

@JsProperty
fun setA(x: Int) {
  f = x + 2
}

@JsProperty(name = "abc")
fun getB(): Int {
  return f + 3
}

@JsProperty(name = "abc")
fun setB(x: Int) {
  f = x + 4
}

/** Tests for non native instance JsProperty. */
open class Bar(private var f: Int) {
  @JsProperty private var privateField: Int = -1

  @JvmField @JsProperty(name = "f") var instanceField: Int = 1

  @JsProperty
  open fun getA(): Int {
    return f + 1
  }

  @JsProperty
  open fun setA(x: Int) {
    f = x + 2
  }

  @JsProperty(name = "abc")
  fun getB(): Int {
    return f + 3
  }

  @JsProperty(name = "abc")
  fun setB(x: Int) {
    f = x + 4
  }

  companion object {
    @JvmField @JsProperty(name = "f") var staticFieldSameJsNameAsInstanceField: Int = 2

    @JsProperty(name = "abc")
    @JvmStatic
    fun getStaticPropertySameJsNameAsInstanceProperty(): Int {
      return 4
    }
  }
}

class SubBar(f: Int) : Bar(f) {
  override fun getA(): Int {
    return super.getA()
  }

  override fun setA(x: Int) {
    super.setA(x)
  }
}

/** Tests for Kotlin properties with JsProperty. */
class Buzz(@JsProperty val f: Int) {
  val fieldGetter: Int
    @JsProperty get() = 10

  val backingFieldGetter: Int = 20
    @JsProperty get

  var backingFieldSetter: Int = 30
    @JsProperty set

  var fieldGetterAndSetter: Int
    @JsProperty get() = 40
    @JsProperty set(x) {}

  var fieldNonJsPropertySetter: Int
    @JsProperty get() = 50
    set(x) {}

  var fieldNonJsPropertyGetter: Int
    get() = 60
    @JsProperty set(x) {}

  @JsProperty(name = "otherName") var fieldWithCustomName: Int = 70

  var getterSetterWithCustomName: Int = 80
    @JsProperty(name = "anotherName") get
    @JsProperty(name = "mismatchedName") set
}

/** Tests for read only JsProperty. */
class ReadOnlyJsProperty {
  @JsProperty val a: Int = 1

  @JsProperty val instanceFinalField: Int

  init {
    this.instanceFinalField = 10
  }

  @JsProperty
  fun getC(): Int {
    return 3
  }

  companion object {
    @JsProperty const val b: Int = 2

    @JsProperty @JvmStatic val staticFinalField: Int = getD()

    @JsProperty
    @JvmStatic
    fun getD(): Int {
      return 4
    }
  }
}

@JsProperty val c: Int = 3

@JsProperty
fun getD(): Int {
  return 4
}

@JsProperty(name = "Math.PI", namespace = JsPackage.GLOBAL) external fun getNativeB(): Double

val nativeProperty: Double
  @JsProperty(name = "Math.E", namespace = JsPackage.GLOBAL) external get

interface InterfaceWithJsProperties {
  @JsProperty val x: Int
  @JsProperty var y: Int
  @JsProperty(name = "zz") val z: Int
  @JsProperty(name = "rr") var r: Int
  @get:JsProperty(name = "ss") val s: Int
  @get:JsProperty(name = "tt") var t: Int

  val u: Int
    @JsProperty get

  var v: Int
    @JsProperty get

  val w: Int
    @JsProperty(name = "ww") get

  val c: Int
    @JsProperty(name = "cc") get() = 10

  @get:JsProperty(name = "dd") @set:JsProperty(name = "dd2") var d: Int

  var e: Int
    @JsProperty get
    @JsProperty set
}

interface InterfaceWithDefaultJsProperties {
  @JsProperty
  var m: Int
    get() = 3
    set(value) {}
}

class ImplementsInterfaceWithDefaultJsProperties : InterfaceWithDefaultJsProperties

interface InterfaceWithStaticJsProperties {
  companion object {
    @JsProperty const val a = 1

    @JsProperty
    @JvmStatic
    fun getB(): Int {
      return a + 2
    }

    @JsProperty @JvmStatic fun setB(x: Int) {}
  }
}

class ClassWithJvmField {
  @JvmField @JsProperty(name = "custom_f") var f = 1

  companion object {
    @JvmField @JsProperty(name = "custom_x") var x = 1
  }
}

open class ValueHolder {
  @JsProperty @JvmField var value: Any? = null
}

class HasFieldAndGetterSetterFuns : ValueHolder() {
  fun getValue(): Any? = Any()

  fun setValue(v: Any?) {}
}

class Main {
  fun testNativeJsProperty() {
    FooWithNativeProperty().getA()
    FooWithNativeProperty().b
    getNativeB()
    nativeProperty
  }

  fun testStaticJsProperty() {
    getA()
    setA(10)
    getB()
    setB(10)

    var r = InterfaceWithStaticJsProperties.a
    InterfaceWithStaticJsProperties.getB()
    InterfaceWithStaticJsProperties.setB(10)

    r = Bar.staticFieldSameJsNameAsInstanceField
    r = Bar.getStaticPropertySameJsNameAsInstanceProperty()
  }

  fun testInstanceJsProperty() {
    val bar = Bar(0)
    bar.getA()
    bar.setA(10)
    bar.getB()
    bar.setB(10)

    val subBar = SubBar(0)
    subBar.getA()
    subBar.setA(10)
  }

  fun testFromJava() {
    JavaFoo().bar()
    JavaFoo().buzz
    var x = JavaFoo().field
    x = JavaFoo.staticField
  }

  fun testJvmField() {
    var z = ClassWithJvmField().f
    z = ClassWithJvmField.Companion.x
    z = ClassWithJvmField.x
  }

  fun testHasExplicitGetterSetterFuns() {
    val x = HasFieldAndGetterSetterFuns()
    x.setValue("a")
    x.getValue()

    val y = OtherHasFieldAndGetterSetterFuns()
    y.setValue("a")
    y.getValue()
  }

  fun testReadOnlyJsProperty() {
    val readOnlyJsProperty = ReadOnlyJsProperty()
    var r = readOnlyJsProperty.a
    r = ReadOnlyJsProperty.b
    r = readOnlyJsProperty.instanceFinalField
    r = ReadOnlyJsProperty.staticFinalField
    readOnlyJsProperty.getC()
    ReadOnlyJsProperty.getD()
  }

  fun testJavaBeanConventions() {
    val o = JavaBeanConventions()
    val x = o.xCoord
    val y = o.yCoord
    o.yCoord = 10
    val r = o.isReady
    val v = o.isValid
    o.isValid = true
    // TODO(b/561808785): Uncomment when the above properties are uncommented.
    // val v2 = o.valid
    // val f = o.isFoo
  }
}

class KotlinProperties {
  @JsProperty
  val a = 10
    get() = field + 1

  @JsProperty
  val b = 20
    get

  @JsProperty val c = 30

  @JsProperty
  private val d = 40
    get() = field + 1

  @JsProperty
  private val e = 50
    get

  @JsProperty private val f = 60

  @JsProperty
  var g = 70
    get() = field + 1
    set(value) {
      field = value + 1
    }

  @JsProperty
  var h = 80
    get
    set

  @JsProperty var i = 90

  @JsProperty
  var j = 100
    set(value) {
      field = value + 1
    }

  @JsProperty
  var k = 110
    set

  @JsProperty
  private var l = 120
    get() = field + 1
    set(value) {
      field = value + 1
    }

  @JsProperty
  private var m = 130
    get
    set

  @JsProperty private var n = 140

  @JsProperty
  private var o = 150
    set(value) {
      field = value + 1
    }

  @JsProperty
  private var p = 160
    set
}

/** Tests for property naming mismatches between Kotlin and JavaBeans conventions (b/561808785). */
class JavaBeanConventions {
  // Single-letter prefix properties:
  // In Kotlin, the property name is "xCoord", but kotlinc generates getter "getXCoord()".
  // Due to JavaBeans Introspector.decapitalize (preserving uppercase if 2nd char is uppercase),
  // J2CL generates JS property name "XCoord".
  @JsProperty val xCoord: Int = 1
  @JsProperty var yCoord: Int = 2

  // Boolean properties with 'is' prefix:
  // In Kotlin, the property name is "isReady"/"isValid", but kotlinc generates getter "isReady()",
  // "isValid()", and setter "setValid()". JavaBeans convention strips "is"/"set", turning them
  // into JS property name "ready"/"valid".
  @JsProperty val isReady: Boolean = true
  @JsProperty var isValid: Boolean = false

  // TODO(b/561808785): Uncomment when property name collision is resolved.
  // Both 'valid' and 'isValid' map to the same JavaScript property name 'valid'.
  // @JsProperty val valid: Boolean = true

  // TODO(b/561808785): Uncomment when nullable boolean is supported on 'is...' properties.
  // Kotlin's Boolean? compiles to boxed Boolean, which is rejected by J2CL for 'is...' getters.
  // @JsProperty val isFoo: Boolean? = true
}
