/*
 * Copyright 2023 Google Inc.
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
package com.google.j2cl.integration.testing;

final class Platform {
  static final int RUNTIME_ENVIRONMENT = Environment.NATIVE;

  static final boolean IS_J2KT = true;

  static boolean isExpectedException(Throwable e, Class<? extends Exception> exceptionClass) {
    // On J2KT Native, bridged JDK exceptions (e.g. java.lang.IllegalStateException) are subclasses
    // of their Kotlin native counterparts (kotlin.IllegalStateException), so exact class identity
    // fails when Java code instantiates them directly.
    return exceptionClass.isInstance(e);
  }

  private Platform() {}
}
