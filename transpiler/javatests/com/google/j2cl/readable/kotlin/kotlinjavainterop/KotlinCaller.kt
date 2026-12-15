/*
 * Copyright 2026 Google Inc.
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
package kotlinjavainterop

fun testRecordUsage() {
  val record = JavaRecord(123, "test")
  val value = record.value
  val name = record.name
  val upperName = record.getUppercasedName()
}

fun testMethodAccess() {
  val record = JavaRecord(456, "test2")
  val value = record.value()
  val name = record.name()
}

// The JsInterop annotations of the entries of a Java enum must be honored.
fun testJsTypeEnumUsage() {
  val implicitMember = JavaJsTypeEnum.IMPLICIT_MEMBER
  val explicitMember = JavaJsTypeEnum.EXPLICIT_MEMBER
  val ignoredMember = JavaJsTypeEnum.IGNORED_MEMBER
}

// A generic Kotlin class referenced from Java must keep its type arguments.
fun testGenericKotlinClassFromJava() {
  // TODO(b/519674658): Remove the cast once the type argument is no longer dropped.
  // val box: IntermediateKotlinBox<String> = JavaBoxFactory.createBox()
  val box: IntermediateKotlinBox<String> =
    JavaBoxFactory.createBox() as IntermediateKotlinBox<String>
}
