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
package specialoverrides

abstract class MyList : MutableList<String> {
  override val size: Int
    get() = 0

  // overrides java.util.Collection.contains(Object)
  override fun contains(element: String): Boolean {
    return false
  }

  // overrides java.util.Collection.containsAll(Collection<?>)
  override fun containsAll(elements: Collection<String>): Boolean {
    return false
  }

  // overrides java.util.List.indexOf(Object)
  override fun indexOf(element: String): Int {
    return 0
  }

  // overrides java.util.List.lastIndexOf(Object)
  override fun lastIndexOf(element: String): Int {
    return 0
  }

  // overrides java.util.Collection.remove(Object)
  override fun remove(element: String): Boolean {
    return false
  }
}

abstract class MyIntList : MutableList<Int> {
  // overrides java.util.Collection.contains(Object)
  override fun contains(element: Int): Boolean {
    return false
  }

  // overrides java.util.Collection.containsAll(Collection<?>)
  override fun containsAll(elements: Collection<Int>): Boolean {
    return false
  }
}

abstract class MyTExtendsStringList<T : String> : MutableList<T> {
  // overrides java.util.Collection.contains(Object)
  override fun contains(element: T): Boolean {
    return false
  }

  // overrides java.util.Collection.containsAll(Collection<?>)
  override fun containsAll(elements: Collection<T>): Boolean {
    return false
  }
}

abstract class MyMap : MutableMap<String, Int?> {
  override val size: Int
    get() = 1

  override fun containsKey(key: String): Boolean {
    return false
  }

  override fun containsValue(value: Int?): Boolean {
    return false
  }

  override fun get(key: String): Int? {
    return null
  }

  override fun getOrDefault(key: String, default: Int?): Int? {
    return null
  }

  override fun remove(key: String): Int? {
    return null
  }
}

abstract class MyIntIntMap : MutableMap<Int, Int> {
  override fun containsKey(key: Int): Boolean {
    return false
  }

  override fun getOrDefault(key: Int, default: Int): Int {
    return null!!
  }
}

abstract class MyTExtendsStringTExtendsStringMap<T : String> : MutableMap<T, T> {
  override fun containsKey(key: T): Boolean {
    return false
  }

  override fun getOrDefault(key: T, default: T): T {
    return null!!
  }
}

abstract class MyGenericList<E> : MutableList<E> {
  override val size: Int
    get() = 0

  // overrides java.util.Collection.contains(Object)
  override fun contains(element: E): Boolean {
    return false
  }

  // overrides java.util.Collection.containsAll(Collection<?>)
  override fun containsAll(elements: Collection<E>): Boolean {
    return false
  }

  // overrides java.util.List.indexOf(Object)
  override fun indexOf(element: E): Int {
    return 0
  }

  // overrides java.util.List.lastIndexOf(Object)
  override fun lastIndexOf(element: E): Int {
    return 0
  }

  // overrides java.util.Collection.remove(Object)
  override fun remove(element: E): Boolean {
    return false
  }
}

abstract class SpecializesMyGeneric : MyGenericList<String>() {
  override val size: Int
    get() = 0

  // overrides java.util.Collection.contains(Object)
  override fun contains(element: String): Boolean {
    return false
  }

  // overrides java.util.Collection.containsAll(Collection<?>)
  override fun containsAll(elements: Collection<String>): Boolean {
    return false
  }

  // overrides java.util.List.indexOf(Object)
  override fun indexOf(element: String): Int {
    return 0
  }

  // overrides java.util.List.lastIndexOf(Object)
  override fun lastIndexOf(element: String): Int {
    return 0
  }

  // overrides java.util.Collection.remove(Object)
  override fun remove(element: String): Boolean {
    return false
  }
}

abstract class MyGenericValueMap<V> : MutableMap<String, V> {
  override fun get(key: String): V? {
    return null
  }
}

abstract class SpecializesMyGenericValueMap : MyGenericValueMap<String>() {
  override fun get(key: String): String? {
    return null
  }
}

abstract class MyGenericMap<K, V> : MutableMap<K, V> {
  @Suppress("USELESS_CAST")
  override fun getOrDefault(key: K, defaultValue: V): V {
    return if (containsKey(key)) lookup(key as K) else defaultValue
  }

  abstract fun lookup(key: K): V
}

// TODO(b/502705596): In the specialized subtypes below, the `getOrDefault` bridge should take `key`
// as `*` and delegate to the special bridge that checks the type of `key`. Instead it takes `key`
// as `string`, which Closure reports as an invalid override of `Map.getOrDefault`, and casts `key`
// to `String`.
abstract class SpecializesMyGenericMap : MyGenericMap<String, String>() {
  override fun getOrDefault(key: String, defaultValue: String): String {
    return super.getOrDefault(key, defaultValue)
  }
}

abstract class InheritsMyGenericMap : MyGenericMap<String, String>()

abstract class MyBoundedGenericMap<K : Comparable<K>, V> : MutableMap<K, V> {
  override fun getOrDefault(key: K, defaultValue: V): V {
    return if (containsKey(key)) lookup(key) else defaultValue
  }

  abstract fun lookup(key: K): V
}

abstract class SpecializesMyBoundedGenericMap : MyBoundedGenericMap<String, String>() {
  override fun getOrDefault(key: String, defaultValue: String): String {
    return super.getOrDefault(key, defaultValue)
  }
}

interface MyGenericMapInterface<K, V> : MutableMap<K, V> {
  override fun getOrDefault(key: K, defaultValue: V): V {
    return if (containsKey(key)) lookup(key) else defaultValue
  }

  fun lookup(key: K): V
}

abstract class SpecializesMyGenericMapInterface : MyGenericMapInterface<String, String> {
  override fun getOrDefault(key: String, defaultValue: String): String {
    return super.getOrDefault(key, defaultValue)
  }
}

abstract class InheritsMyGenericMapInterface : MyGenericMapInterface<String, String>

fun callRemove(list: MutableList<String>, intList: MutableList<Int>) {
  // Calls java.util.List.remove(Object), which must not be confused with List.remove(int) (i.e.
  // Kotlin's `removeAt`).
  list.remove("a")
  intList.remove(1)
  intList.removeAt(1)
}
