/*
 * Copyright 2023 Google Inc.
 *
 * Licensed under the Apache License, Version 2.0 (the "License"); you may not
 * use this file except in compliance with the License. You may obtain a copy of
 * the License at
 *
 * http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS, WITHOUT
 * WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied. See the
 * License for the specific language governing permissions and limitations under
 * the License.
 */
goog.module('wasmjsinterop.helper');

const Foo = goog.require('test.Foo');
const Long = goog.require('goog.math.Long');

/**
 * @param {?string} a
 * @param {?string} b
 * @return {?string}
 * @public
 */
function appendInJs(a, b) {
  if (a == null || b == null) {
    return null;
  }
  return a + b;
}

/**
 * @param {?number} a
 * @param {?number} b
 * @return {?number}
 * @public
 */
function sumDoublesInJs(a, b) {
  if (a == null || b == null) {
    return null;
  }
  return a + b;
}

/**
 * @param {*} o
 * @return {*}
 * @public
 */
function identityInJs(o) {
  return o;
}

/**
 * @param {?boolean} a
 * @param {?boolean} b
 * @return {?boolean}
 * @public
 */
function andBooleansInJs(a, b) {
  if (a == null || b == null) {
    return null;
  }
  return a && b;
}

/**
 * @param {?Long} a
 * @param {?Long} b
 * @return {?Long}
 * @public
 */
function sumLongsInJs(a, b) {
  if (a == null || b == null) {
    return null;
  }
  return a.add(b);
}

/**
 * @return {*}
 * @public
 */
function getJsNull() {
  return null;
}

/**
 * @return {*}
 * @public
 */
function getJsUndefined() {
  return undefined;
}

/**
 * @return {*}
 * @public
 */
function getJsTrue() {
  return true;
}

/**
 * @return {*}
 * @public
 */
function getJsFalse() {
  return false;
}

/**
 * @return {*}
 * @public
 */
function getJsOnePointFive() {
  return 1.5;
}

/**
 * @return {*}
 * @public
 */
function getJsHello() {
  return "hello";
}

/**
 * @return {*}
 * @public
 */
function getJsFoo() {
  return new Foo(5);
}

/**
 * @return {*}
 * @public
 */
function getJsFooArray() {
  return [new Foo(5), new Foo(6)];
}

const sharedFoo = new Foo(7);

/**
 * @return {*}
 * @public
 */
function getSharedJsFoo() {
  return sharedFoo;
}

exports = {
  andBooleansInJs,
  appendInJs,
  identityInJs,
  sumDoublesInJs,
  sumLongsInJs,
  getJsNull,
  getJsUndefined,
  getJsTrue,
  getJsFalse,
  getJsOnePointFive,
  getJsHello,
  getJsFoo,
  getJsFooArray,
  getSharedJsFoo,
};
