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

goog.module('jstypenative.helper');

/**
 * @return {*}
 */
exports.createNativeObjectWithToString = function() {
  return {toString: function() { return 'Native type'; }};
};

/**
 * @return {*}
 */
exports.createNativeObject = function() {
  return {};
};

/**
 * @return {*}
 */
exports.createNativeArray = function() {
  return [];
};

/**
 * @return {*}
 */
exports.createFunction = function() {
  return function() {};
};

/**
 * @return {*}
 */
exports.createNumber = function() {
  return 42;
};

/**
 * @return {*}
 */
exports.createBoxedNumber = function() {
  return new Number(42);
};

/**
 * @return {*}
 */
exports.createBoxedString = function() {
  return new String('hello');
};

/**
 * @param {number} a
 * @param {number} b
 * @return {*}
 */
exports.createNativeObjectWithEqualsAndHashCode = function(a, b) {
  let newClass = class {
    constructor() {
      /** @public {number} */
      this.a = a;
      /** @public {number} */
      this.b = b;
    }

    /** @return {number} */
    hashCode() {
      return this.b;
    }
    /**
     * @param {?} other
     * @return {boolean}
     */
    equals(other) {
      return this.a == other.a;
    }
  };
  return new newClass();
};

/**
 * @param {number} a
 * @param {number} b
 * @return {*}
 */
exports.createNativeObjectWithoutEqualsAndHashCode = function(a, b) {
  return {a: a, b: b};
};

/**
 * @return {*}
 */
exports.createNativeButton = function() {
  return document.createElement('button');
};
