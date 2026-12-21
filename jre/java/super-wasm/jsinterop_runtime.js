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

goog.module('j2wasm.JsInteropRuntime');

const Long = goog.require('goog.math.Long');

/**
 * Functions to inject the code from `.native.js` files into the JavaScript
 * constructor/prototype of the corresponding Wasm types, indexed by the
 * ID of the constructor.
 *
 * @const {!Map<string, function((!Function|undefined))>}
 */
const nativeJsInjections = new Map();

/**
 * @param {string} id
 * @return {!Function}
 */
function getWasmConstructor(id) {
  const ctors = /** @type {!Object<string, !Function>|undefined} */ (globalThis.j2wasmJsConstructors);
  if (goog.DEBUG) {
    if (!ctors || !ctors[id]) {
      throw new Error(
          `Attempted to use WASM type '${id}' before it has been loaded.`);
    }
  }
  return ctors[id];
}

/**
 * Injects the code from `.native.js` files into the constructors of the
 * corresponding Wasm types, and runs the initialization code of the types
 * without a JavaScript constructor.
 */
function injectNativeJs() {
  const ctors = /** @type {!Object<string, !Function>} */ (globalThis.j2wasmJsConstructors);
  nativeJsInjections.forEach((inject, id) => {
    const ctor = ctors[id];
    // 2 cases: 1) We're given an inject function taking a ctor. In this case we
    // expect that the ctor exists. 2) We're given an inject function taking no
    // arguments. In this case it's initialization-only code and we don't need
    // the ctor.
    if (goog.DEBUG && !ctor && inject.length > 0) {
      throw new Error(
          `Missing JavaScript constructor for WASM type '${id}' to inject ` +
          `its '.native.js' code into.`);
    }
    inject(ctor);
  });
}

/**
 * Creates a proxy for the given exported constructor that intercepts
 * instantiation and static calls.
 *
 * @param {string} id The ID of the exported constructor.
 * @param {number=} varargsParamIndex The index of the varargs parameter of the
 *     constructor, if it is varargs.
 * @return {T} The proxy.
 * @template T
 */
function constructorProxy(id, varargsParamIndex) {
  const proxy = new Proxy(
      function() {},
      {
        construct(target, args, newTarget) {
          if (newTarget !== proxy) {
            throw new TypeError('WASM types cannot be subtyped');
          }
          if (varargsParamIndex !== undefined) {
            args = packVarargs(args, varargsParamIndex);
          }
          return new (getWasmConstructor(id))(...args);
        },
        get(target, property, receiver) {
          return Reflect.get(getWasmConstructor(id), property, receiver);
        },
        set(target, property, value, receiver) {
          return Reflect.set(getWasmConstructor(id), property, value, receiver);
        },
      });
  return proxy;
}

/**
 * To be called in Wasm to invoke a JS function, for example when receiving
 * a function from JS.
 *
 * @param {function(...?): ?} fn
 * @param {...?} args
 * @return {?}
 */
function invokeJsFunction(fn, ...args) {
  return fn(...args);
}

/**
 * To be called by Wasm to expose a function to JS.
 *
 * @param {function(!Object, ...?): ?} fn
 * @param {!Object} adapter
 * @return {function(...?): ?}
 */
function bindJsFunction(fn, adapter) {
  // `fn` is always an exported Wasm function and does not have a `this`
  // context, so we pass `null` as the `thisArg` and bind `adapter` as its
  // first argument.
  const f = fn.bind(null, adapter);
  f['__j2wasm$adaptor'] = adapter;
  return f;
}

/**
 * Packs the arguments of a call to a varargs function the way Wasm expects
 * them, i.e. with the varargs collected into an array.
 *
 * @param {!Array<*>} args The arguments of the call.
 * @param {number} varargsParamIndex The index of the varargs parameter.
 * @return {!Array<*>}
 */
function packVarargs(args, varargsParamIndex) {
  const varargs = args.splice(varargsParamIndex);
  // If parameters preceding the varargs were omitted, this leaves holes that
  // are passed as `undefined`, which is what JavaScript passes for them.
  args[varargsParamIndex] = varargs;
  return args;
}

/**
 * To be called by Wasm to expose a varargs function to JS.
 *
 * Unlike in `bindJsFunction`, the function exposed to JS is not `fn` itself
 * since `fn` expects the varargs as an array.
 *
 * @param {function(!Object, ...?): ?} fn The Wasm export bridge function.
 * @param {!Object} adapter The JsFunction adaptor.
 * @param {number} varargsParamIndex The index of the varargs parameter of the
 *     JsFunction.
 * @return {function(...?): ?}
 */
function bindVarargsJsFunction(fn, adapter, varargsParamIndex) {
  const f = (...args) => fn(adapter, ...packVarargs(args, varargsParamIndex));
  f['__j2wasm$adaptor'] = adapter;
  return f;
}

/**
 * Wraps an exported varargs method so that JS callers can pass the varargs as
 * individual arguments.
 *
 * @param {!Object} target The constructor or prototype that holds the method.
 * @param {string} name The name of the method.
 * @param {number} varargsParamIndex The index of the varargs parameter.
 */
function wrapVarargsMethod(target, name, varargsParamIndex) {
  const original = /** @type {!Function} */ (target[name]);
  target[name] =
      /**
       * @this {*}
       * @param {...?} args
       * @return {?}
       */
      function(...args) {
        return original.apply(this, packVarargs(args, varargsParamIndex));
      };
}

/**
 * Gets the JsFunction adaptor for the given function.
 *
 * @param {function(...?): ?} fn
 * @return {*}
 */
function getAdaptor(fn) {
  return fn['__j2wasm$adaptor'] || null;
}

/**
 * Sets the JsFunction adaptor for the given function.
 *
 * @param {function(...?): ?} fn
 * @param {*} adapter
 */
function setAdaptor(fn, adapter) {
  fn['__j2wasm$adaptor'] = adapter;
}

/**
 * @param {*} x
 * @return {number}
 */
function typeOf(x) {
  if (x == null) {
    return 0;
  }

  switch (typeof x) {
    case 'string':
      return 1;
    case 'boolean':
      return 2;
    case 'number':
      return 3;
    case 'function':
      return 5;
    default:
      if (x instanceof Long) {
        return 4;
      }
      return 6;
  }
}

const identityHashCodes = new WeakMap();
let nextIdentityHashCode = 0;

/**
 * Returns a hash code for a JS value that stays the same for the same object, so that the
 * JsObject wrappers of one JS object (a new wrapper is made each time the object crosses into
 * Java as java.lang.Object) have the same hashCode().
 */
function getIdentityHashCode(x) {
  if (x === null || (typeof x !== 'object' && typeof x !== 'function')) {
    // Values that cannot be WeakMap keys (bigint, symbol): hash their string form.
    const s = String(x);
    let h = 0;
    for (let i = 0; i < s.length; i++) {
      h = (31 * h + s.charCodeAt(i)) | 0;
    }
    return h;
  }
  let h = identityHashCodes.get(x);
  if (h === undefined) {
    h = nextIdentityHashCode = (nextIdentityHashCode + 1) | 0;
    identityHashCodes.set(x, h);
  }
  return h;
}

exports = {
  bindJsFunction,
  bindVarargsJsFunction,
  getAdaptor,
  getIdentityHashCode,
  setAdaptor,
  constructorProxy,
  injectNativeJs,
  invokeJsFunction,
  nativeJsInjections,
  typeOf,
  wrapVarargsMethod,
};
