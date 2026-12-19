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

goog.module('jstypevarargs.helper');

const Inner = goog.require('jstypevarargs.Main.VarargsCtor.Inner');
const Long = goog.require('goog.math.Long');
const Varargs = goog.require('jstypevarargs.Main.Varargs');
const VarargsBridges = goog.requireType('jstypevarargs.Main.VarargsBridges');
const VarargsCtor = goog.require('jstypevarargs.Main.VarargsCtor');
const VarargsInterface = goog.requireType('jstypevarargs.Main.VarargsInterface');

/**
 * @return {?number}
 */
exports.callSumAndMultiply = function() {
  return Varargs.sumAndMultiply(10, 1, 2);
};

/**
 * @return {number}
 */
exports.callF1 = function() {
  return Varargs.f1(10, 1, 2);
};

/**
 * @return {number}
 */
exports.callF2 = function() {
  return Varargs.f2(1, 2);
};

/**
 * @param {!Varargs} m
 * @return {number}
 */
exports.callF3 = function(m) {
  return m.f3(10, 1, 2);
};

/**
 * @param {!Varargs} m
 * @return {number}
 */
exports.callF4 = function(m) {
  return m.f4(1, 2);
};

/**
 * @param {*} a
 * @return {number}
 */
exports.callJsFunction = function(a) {
  return (/** @type {!Function} */ (a))(0, null, null);
};

/**
 * @param {*} a
 * @param {!Varargs} m1
 * @param {!Varargs} m2
 * @return {number}
 */
exports.callJsFunctionWithArgs = function(a, m1, m2) {
  return (/** @type {!Function} */ (a))(1, m1, m2);
};

/**
 * @param {!VarargsBridges<?, ?>} bridges
 * @return {?string}
 */
exports.callVarargsOverriddenByArray = function(bridges) {
  return bridges.varargsOverriddenByArray('a', 'b');
};

/**
 * @param {!VarargsInterface} i
 * @return {number}
 */
exports.callVarargsInterface = function(i) {
  return i.f2(1, 2);
};

/**
 * @return {number}
 */
exports.callVarargsCtor = function() {
  return new VarargsCtor(10, 1, 2).value;
};

/**
 * @return {number}
 */
exports.callVarargsCtorViaInstance = function() {
  const instance = /** @type {!Object} */ (new VarargsCtor(1));
  const ctor = /** @type {typeof VarargsCtor} */ (instance.constructor);
  return new ctor(10, 1, 2).value;
};

/**
 * @param {!VarargsCtor} outer
 * @return {number}
 */
exports.callInnerVarargsCtor = function(outer) {
  return new Inner(outer, 1, 2).value;
};

/**
 * @return {?string}
 */
exports.callOptional = function() {
  return Varargs.optional();
};

/**
 * @return {?string}
 */
exports.callOptionalUndefined = function() {
  return Varargs.optional(undefined, 1, 2);
};

/**
 * @param {...*} values
 * @return {number}
 */
exports.countArgs = function(...values) {
  return values.length;
};

/**
 * @param {...number} values
 * @return {number}
 */
exports.sumNativeInts = function(...values) {
  return values.reduce((acc, v) => acc + v, 0);
};

/**
 * @param {...number} values
 * @return {number}
 */
exports.sumNativeDoubles = function(...values) {
  return values.reduce((acc, v) => acc + v, 0);
};

/**
 * @param {...!Long} values
 * @return {!Long}
 */
exports.sumNativeLongs = function(...values) {
  return values.reduce((acc, v) => acc.add(v), Long.fromNumber(0));
};

/**
 * @param {...boolean} values
 * @return {number}
 */
exports.countNativeTrues = function(...values) {
  // TODO(b/584395594): We can't really count the number of trues because
  // primitive booleans cross the boundary as 0 or 1.
  return values.filter((v) => !!v).length;
};

/**
 * @param {...?string} values
 * @return {string}
 */
exports.joinNativeStrings = function(...values) {
  return values.map((v) => v == null ? 'null' : v).join(',');
};

/**
 * @param {...*} values
 * @return {number}
 */
exports.countNativeObjects = function(...values) {
  return values.length;
};

/**
 * @param {...function():number} functions
 * @return {number}
 */
exports.sumNativeFunctions = function(...functions) {
  return functions.reduce((acc, f) => acc + f(), 0);
};

/**
 * Describes each argument as either an array with its length or a plain value.
 * @param {...*} values
 * @return {string}
 */
exports.describeArgs = function(...values) {
  return values.map((v) => Array.isArray(v) ? 'array:' + v.length : 'value')
      .join(',');
};
