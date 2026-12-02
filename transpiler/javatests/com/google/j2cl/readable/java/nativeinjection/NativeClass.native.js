// Copyright 2017 Google Inc.
//
// Licensed under the Apache License, Version 2.0 (the "License");
// you may not use this file except in compliance with the License.
// You may obtain a copy of the License at
//
//     https://www.apache.org/licenses/LICENSE-2.0
//
// Unless required by applicable law or agreed to in writing, software
// distributed under the License is distributed on an "AS IS" BASIS,
// WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
// See the License for the specific language governing permissions and
// limitations under the License.

/** @suppress {extraRequire} */
const JavaLangObject = goog.requireType('java.lang.Object');
const SomeOtherName = goog.requireType('some.other.pkg.SomeOtherName');

/**
 * Replaces the native instance method 'nativeInstanceMethod' in NativeClass.
 * @return {string}
 * @public
 */
NativeClass.prototype.nativeInstanceMethod = function() {
  return 'nativeInstanceMethod';
};

/**
 * Replaces the native static method 'nativeStaticMethod' in NativeClass.
 * @return {NativeClass}
 * @public
 */
NativeClass.nativeStaticMethod = function() {
  return null;
};

/**
 * Replaces the native static method 'notPublicNativeStaticMethod' in
 * NativeClass.
 * @return {NativeClass}
 * @public
 */
NativeClass.notPublicNativeStaticMethod = function() {
  return null;
};

/**
 * Accepts and returns another exposed type imported by this file.
 * @param {?SomeOtherName} value
 * @return {?SomeOtherName}
 * @public
 */
NativeClass.takesOtherType = function(value) {
  return value;
};

/**
 * Replaces the native static method 'nativeStaticMethodWithJsEnum' in
 * NativeClass.
 * @param {?SomeJsEnum} e
 * @public
 */
NativeClass.nativeStaticMethodWithJsEnum = function(e) {};
