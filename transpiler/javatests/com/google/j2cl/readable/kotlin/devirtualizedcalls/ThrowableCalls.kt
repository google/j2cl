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
package devirtualizedcalls

/** Test calls to `java.lang.Object` methods that `java.lang.Throwable` overrides. */
class ThrowableCalls {
  private class CustomException : RuntimeException()

  private class CustomExceptionWithSuperCall : RuntimeException() {
    override fun toString(): String = super.toString()
  }

  // TODO(b/575976068): These calls should not go through the `$Objects` trampoline.
  fun main() {
    val throwable = Throwable()
    throwable.toString()

    val exception = Exception()
    exception.toString()

    val customException = CustomException()
    customException.toString()

    val nullableThrowable: Throwable? = throwable
    nullableThrowable?.toString()

    val toStringReference = throwable::toString
  }
}
