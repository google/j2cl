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
package jvmstatic

import jsinterop.annotations.JsMethod
import jsinterop.annotations.JsProperty

open class ClassWithCompanion {
  // Needed to avoid compilation error: "Classes that contain only a companion object should be
  // replaced with a named object declaration"
  val instanceProperty = 0

  companion object {
    @JvmStatic val foo = f(this)

    @JvmStatic
    val bar =
      object {
        fun foo(): Any {
          return object {
            fun foo() = nonJvmStatic()
          }
        }
      }

    @JvmStatic val staticProperty = 1

    @JvmStatic fun staticFunction() = 2

    @JvmStatic internal val staticInternalProperty = 3

    @JvmStatic
    internal fun staticInternalFunction() {
      val foo =
        object {
          fun foo() {
            nonJvmStatic()
          }
        }
    }

    @JvmStatic protected fun staticProtectedFunction() {}

    @JsProperty @JvmStatic val staticJsProperty = 2

    @JvmStatic
    val staticJsPropertyWithGetter = 2
      @JsProperty get

    @JsProperty @JvmStatic fun getStaticJsPropertyMethod() = 4

    @JsMethod @JvmStatic fun staticJsMethod() = 3

    fun nonJvmStatic() = 4

    @JvmStatic
    fun <T, V> staticMethodWithTypeParameter(): Foo<T, V>? {
      return null
    }
  }
}

interface Foo<T, V> {
  fun f(o: V): T
}

fun f(o: Any): Any = o

class GenericClassWithCompanion<T> {
  @JvmField var field: T? = null

  companion object {
    // TODO(b/349215941): References to `T` in the body of this @JvmStatic function do not
    // resolve to the function's own type parameter `T`; they end up typed as `?` or as the
    // class's `T`.
    @JvmStatic
    fun <T> staticGenericFunction(t: T): GenericClassWithCompanion<T> {
      val f: (T) -> T = { it }
      f(t)
      val o =
        object {
          fun get(): T = t
        }
      o.get()
      class Local(val value: T)
      Local(t).value
      val instance = GenericClassWithCompanion<T>()
      instance.field = t
      return instance
    }
  }
}

object KotlinObjectWithStaticMembers {
  @JvmStatic val staticProperty = 1

  @JvmStatic fun staticFunction() = 2

  @JsProperty @JvmStatic val staticJsProperty = 2

  @JsMethod @JvmStatic fun staticJsMethod() = 3
}

interface InterfaceWithCompanion {
  companion object {
    @JvmStatic fun staticMethod() = 3
  }
}

fun testJvmStaticCalls() {
  val a = ClassWithCompanion.staticProperty
  val b = ClassWithCompanion.staticFunction()
  val c = ClassWithCompanion.staticInternalProperty
  ClassWithCompanion.staticInternalFunction()

  val d = ClassWithCompanion.staticJsProperty
  val e = ClassWithCompanion.staticJsPropertyWithGetter
  val f = ClassWithCompanion.getStaticJsPropertyMethod()
  val g = ClassWithCompanion.staticJsMethod()

  val h = KotlinObjectWithStaticMembers.staticProperty
  val i = KotlinObjectWithStaticMembers.staticFunction()
  val j = KotlinObjectWithStaticMembers.staticJsProperty
  val k = KotlinObjectWithStaticMembers.staticJsMethod()

  val l = InterfaceWithCompanion.staticMethod()

  class Foo : ClassWithCompanion() {
    fun f() {
      ClassWithCompanion.staticProtectedFunction()
    }
  }
}
