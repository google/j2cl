// Copyright 2026 Google Inc.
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

goog.module('nativeinjection.helper');

/**
 * The value set by the '.native.js' file of LoadTimeOnlyCode.
 * @const {string}
 */
exports.LOAD_TIME_ONLY_CODE_VALUE = 'initialized';

/**
 * @return {string}
 * @public
 */
exports.getLoadTimeOnlyCodeValue = function() {
  return goog.global['loadTimeOnlyCodeValue'];
};

/**
 * @return {?string}
 * @public
 */
exports.getLoadTimeOnlyCodeFromUnreferencedClassValue = function() {
  return goog.global['loadTimeOnlyCodeFromUnreferencedClassValue'] ?? null;
};
