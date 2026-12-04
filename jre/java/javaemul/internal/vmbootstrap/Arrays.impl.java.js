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

/**
 * Impl hand rolled.
 */
goog.module('vmbootstrap.Arrays$impl');


let Class = goog.forwardDeclare('java.lang.Class');
const Constructor = goog.require('javaemul.internal.Constructor');
let InternalPreconditions = goog.forwardDeclare('javaemul.internal.InternalPreconditions$impl');
let JavaLangObject = goog.forwardDeclare('java.lang.Object');
let Objects = goog.forwardDeclare('vmbootstrap.Objects$impl');
const Util = goog.require('nativebootstrap.Util$impl');

/**
 * The property key for the metadata of the arrays created via this class.
 *
 * A symbol is used so that the metadata is not observable by JavaScript code
 * that inspects the arrays through their string keys (e.g. for-in loops,
 * Object.keys, structured cloning). Its description is only kept in debug mode
 * to minimize code size.
 *
 * @const {symbol}
 */
const ARRAY_METADATA = goog.DEBUG ? Symbol('$$arrayMetadata') : Symbol();

/**
 * Static Array helper and devirtualized functions.
 *
 * @public
 */
class Arrays {
  /**
   * Creates, initializes, and returns an array with the given number of
   * dimensions, lengths and of the given type.
   *
   * @param {!Array<number>} dimensionLengths
   * @param {!Object} leafType
   * @return {!Array<*>}
   * @public
   */
  static $create(dimensionLengths, leafType) {
    return Arrays.$createInternal_(
        dimensionLengths, /** @type {!Constructor} */ (leafType),
        leafType.$isInstance);
  }

  /**
   * Creates, initializes, and returns a native array with the given
   * number of dimensions.
   * Note that this is only used for multi dimension native array creation since
   * single dimension array creation uses a faster code path.
   *
   * @param {!Array<number>} dimensionLengths
   * @return {!Array<*>}
   * @public
   */
  static $createNative(dimensionLengths) {
    return Arrays.$createRecursiveInternal_(dimensionLengths);
  }

  /**
   * @param {!Array<number>} dimensionLengths
   * @param {!Constructor} leafType
   * @param {!Function} leafTypeIsInstance
   * @return {!Array<*>}
   * @private
   */
  static $createInternal_(dimensionLengths, leafType, leafTypeIsInstance) {
    return Arrays.$createRecursiveInternal_(
        dimensionLengths,
        Arrays.$createMetadata_(
            leafType, leafTypeIsInstance, dimensionLengths.length));
  }

  /**
   * @param {!Array<number>} dimensionLengths
   * @param {!Arrays.Metadata_=} metadata
   * @return {!Array<*>}
   * @private
   */
  static $createRecursiveInternal_(dimensionLengths, metadata) {
    let length = dimensionLengths[0];
    if (length == null) {
      return null;
    }

    let array;
    if (dimensionLengths.length > 1) {
      // Contains sub arrays.
      // TODO(b/229137602): Use Array when it stops confusing JsCompiler.
      array = new globalThis.Array(length);
      let subDimensionLengths = dimensionLengths.slice(1);
      let subComponentMetadata =
          metadata && Arrays.$createSubComponentMetadata_(metadata);
      for (let i = 0; i < length; i++) {
        array[i] = Arrays.$createRecursiveInternal_(
            subDimensionLengths, subComponentMetadata);
      }
    } else {
      // Contains leaf type values.
      let leafTypeInitialValue =
          metadata && /** @type {?} */ (metadata.leafType).$initialArrayValue;
      if (leafTypeInitialValue === undefined || length < 0) {
        // No initialization is needed if the initial value is the JS default
        // value. Negative lengths also take this path so that the Array
        // constructor throws.
        // TODO(b/229137602): Use Array when it stops confusing JsCompiler.
        array = new globalThis.Array(length);
      } else {
        // Primitive arrays are not pre-sized but grown while being initialized
        // so that they stay "packed" (i.e. without holes), which allows VMs to
        // use a more efficient representation.
        array = [];
        // Avoid using array.fill(leafTypeInitialValue) here as this will
        // impact side-effect computation and cause unused arrays to be
        // retained.
        for (let index = 0; index < length; index++) {
          array[index] = leafTypeInitialValue;
        }
      }
    }

    if (metadata) {
      /** @type {?} */ (array)[ARRAY_METADATA] = metadata;
    }
    return array;
  }

  /**
   * Creates, initializes, and returns an array with the given number of
   * dimensions, lengths and of the given type.
   *
   * @param {number} currentDimensionLength
   * @param {!Object} leafType
   * @param {function(number):*} initializer
   * @param {number=} numberOfDimensions
   * @return {!Array<*>}
   * @public
   */
  static $createWithInitializer(
      currentDimensionLength, leafType, initializer, numberOfDimensions) {
    return Arrays.$createWithInitializerInternal_(
        numberOfDimensions,
        currentDimensionLength,
        /** @type {!Constructor} */ (leafType),
        leafType.$isInstance,
        initializer,
    );
  }

  /**
   * Creates, initializes, and returns a native array with the given
   * number of dimensions.
   * Note that this is only used for multi dimension native array creation since
   * single dimension array creation uses a faster code path.
   *
   * @param {number} currentDimensionLength
   * @param {function(number):*} initializer
   * @return {!Array<*>}
   * @public
   */
  static $createNativeWithInitializer(currentDimensionLength, initializer) {
    // $createNativeWithInitializer is not forcefully inlined so we explicitly
    // pass undefined rather than use trailing optional params. If this function
    // is ever forcefully inlined this should be reworked to minimize call site
    // code size costs.
    return Arrays.$createWithInitializerInternal_(
        /* numberOfDimensions= */ undefined,
        currentDimensionLength,
        /* leafType= */ undefined,
        /* leafTypeIsInstance= */ undefined,
        initializer,
    );
  }

  /**
   * @param {number|undefined} numberOfDimensions
   * @param {number} currentDimensionLength
   * @param {!Constructor|undefined} leafType
   * @param {!Function|undefined} leafTypeIsInstance
   * @param {function(number):*} initializer
   * @return {!Array<*>}
   * @private
   */
  static $createWithInitializerInternal_(
      numberOfDimensions,
      currentDimensionLength,
      leafType,
      leafTypeIsInstance,
      initializer,
  ) {
    // TODO(b/229137602): Use Array when it stops confusing JsCompiler.
    const array = new globalThis.Array(currentDimensionLength);
    if (leafType && leafTypeIsInstance) {
      array[ARRAY_METADATA] = Arrays.$createMetadata_(
          leafType, leafTypeIsInstance, numberOfDimensions || 1);
    }

    for (let i = 0; i < array.length; i++) {
      array[i] = initializer(i);
    }
    return array;
  }

  /**
   * Returns the given array after marking it with known # of dimensions and
   * leafType.
   * <p>
   * Dimension count is optional and omission indicates 1 dimension.
   * <p>
   * Unlike array creation, the actual lengths of each dimension do not need to
   * be specified because the passed array already contains values.
   *
   * @param {!Array<*>} array
   * @param {!Object} leafType
   * @param {number=} opt_dimensionCount
   * @return {!Array<*>}
   * @public
   */
  static $stampType(array, leafType, opt_dimensionCount) {
    return Arrays.$stampTypeInternal_(
        array,
        /** @type {!Constructor} */ (leafType), leafType.$isInstance,
        opt_dimensionCount);
  }

  /**
   * @param {!Array<*>} array
   * @param {!Constructor} leafType
   * @param {!Function} leafTypeIsInstance
   * @param {number=} opt_dimensionCount
   * @return {!Array<*>}
   * @private
   */
  static $stampTypeInternal_(
      array, leafType, leafTypeIsInstance, opt_dimensionCount) {
    /** @type {?} */ (array)[ARRAY_METADATA] = Arrays.$createMetadata_(
        leafType, leafTypeIsInstance, opt_dimensionCount || 1);
    return array;
  }

  /**
   * @param {!*} array
   * @return {boolean}
   * @public
   */
  static $isStamped(array) {
    return !!(/** @type {?} */ (array))[ARRAY_METADATA];
  }

  static $getElementInitialValue(array) {
    const metadata = Arrays.$getMetadata_(array);
    if (!metadata || metadata.dimensionCount > 1) {
      return undefined;
    }
    return /** @type {?} */ (metadata.leafType).$initialArrayValue;
  }

  /**
   * Sets the given value into the given index in the given array.
   *
   * @template T
   * @param {!Array<*>} array
   * @param {number} index
   * @param {T} value
   * @return {T}
   * @public
   */
  static $set(array, index, value) {
    Arrays.$clinit();

    // TODO(goktug) remove m_isTypeChecked when $canSet_ could be marked or
    // proved as side effect free.
    if (InternalPreconditions.m_isTypeChecked__boolean()) {
      InternalPreconditions.m_checkArrayType__boolean__void(
          value == null || Arrays.$canSet_(array, index, value));
    }

    return array[index] = value;
  }

  /**
   * @template T
   * @param {!Array<*>} array
   * @param {number} index
   * @param {T} value
   * @return {boolean}
   * @private
   */
  static $canSet_(array, index, value) {
    // Only check when the array has metadata.
    const metadata = Arrays.$getMetadata_(array);
    if (metadata) {
      if (metadata.dimensionCount > 1) {
        if (!Arrays.$instanceIsOfTypeInternal_(
                value, metadata.leafType, metadata.leafTypeIsInstance,
                metadata.dimensionCount - 1)) {
          // The inserted array must fit dimensions and the array leaf type.
          return false;
        }
      } else if (value != null && !metadata.leafTypeIsInstance(value)) {
        // The inserted value must fit the array leaf type.
        // If leafType is not a primitive type, a 'null' should always be a
        // legal value. If leafType is a primitive type, value cannot be null
        // because that is illegal in Java.
        return false;
      }
    }
    return true;
  }

  /**
   * Changes the given array's to the given leafType.
   *
   * @param {!Array<*>} array
   * @param {!Array<*>} otherArray
   * @public
   */
  static $copyType(array, otherArray) {
    /** @type {?} */ (array)[ARRAY_METADATA] =
        Arrays.$getMetadata_(otherArray);
  }

  /**
   * Returns whether the given instance is an array, whether it has the given
   * number of dimensions and whether its leaf type is assignable from the given
   * leaf type.
   *
   * @param {*} instance
   * @param {!Object} requiredLeafType
   * @param {number} requiredDimensionCount
   * @return {boolean}
   * @public
   */
  static $instanceIsOfType(instance, requiredLeafType, requiredDimensionCount) {
    return Arrays.$instanceIsOfTypeInternal_(
        instance, /** @type {!Constructor} */ (requiredLeafType),
        requiredLeafType.$isInstance, requiredDimensionCount);
  }

  /**
   * @param {*} instance
   * @param {!Constructor} requiredLeafType
   * @param {!Function} requiredLeafTypeIsInstance
   * @param {number} requiredDimensionCount
   * @return {boolean}
   * @private
   */
  static $instanceIsOfTypeInternal_(
      instance, requiredLeafType, requiredLeafTypeIsInstance,
      requiredDimensionCount) {
    Arrays.$clinit();
    if (instance == null || !Array.isArray(instance)) {
      // Null or not an Array can't cast.
      return false;
    }

    const metadata = Arrays.$getMetadata_(instance) ||
        /** @type {!Arrays.Metadata_} */ ({
                       leafType: JavaLangObject,
                       dimensionCount: 1
                     });

    const effectiveInstanceDimensionCount = metadata.dimensionCount;
    if (effectiveInstanceDimensionCount == requiredDimensionCount) {
      const fromLeafType = metadata.leafType;

      if (fromLeafType === requiredLeafType) {
        return true;
      }

      if (Util.$isPrimitiveType(requiredLeafType) ||
          Util.$isPrimitiveType(fromLeafType)) {
        // Since they are not the same type, they cannot be compatible if either
        // one is a primitive array.
        return false;
      }

      // Array with same dimension is assignable if the leaf type is assignable.
      return requiredLeafTypeIsInstance(fromLeafType.prototype);
    }

    if (effectiveInstanceDimensionCount > requiredDimensionCount) {
      // If shrinking the dimensions then the new leaf type must *be* Object.
      return JavaLangObject == requiredLeafType;
    }
    return false;
  }

  /**
   * Returns whether the given instance is a raw JS array.
   *
   * @param {*} instance
   * @return {boolean}
   * @public
   */
  static $instanceIsOfNative(instance) {
    return Array.isArray(instance);
  }

  /**
   * Casts the provided instance to the provided array type.
   * <p>
   * If the cast is invalid then an exception will be thrown otherwise the
   * provided instance is returned.
   *
   * @param {*} instance
   * @param {!Object} requiredLeafType
   * @param {number} requiredDimensionCount
   * @return {*}
   * @public
   */
  static $castTo(instance, requiredLeafType, requiredDimensionCount) {
    return Arrays.$castToInternal_(
        instance, /** @type {!Constructor} */ (requiredLeafType),
        requiredLeafType.$isInstance, requiredDimensionCount);
  }

  /**
   * @param {*} instance
   * @param {!Constructor} requiredLeafType
   * @param {!Function} requiredLeafTypeIsInstance
   * @param {number} requiredDimensionCount
   * @return {*}
   * @private
   */
  static $castToInternal_(
      instance, requiredLeafType, requiredLeafTypeIsInstance,
      requiredDimensionCount) {
    Arrays.$clinit();
    if (InternalPreconditions.m_isTypeChecked__boolean()) {
      const castSucceeds = instance == null ||
          Arrays.$instanceIsOfTypeInternal_(
              instance, requiredLeafType, requiredLeafTypeIsInstance,
              requiredDimensionCount);
      if (!castSucceeds) {
        // We don't delegate to a common throw function because it confuses
        // JSCompiler's inliner and costs 1% code size.
        const castTypeClass =
            Class.$get(requiredLeafType, requiredDimensionCount);
        const instanceTypeClass =
            Objects.m_getClass__java_lang_Object__java_lang_Class(instance);
        const message = instanceTypeClass.m_getName__java_lang_String() +
            ' cannot be cast to ' + castTypeClass.m_getName__java_lang_String();
        InternalPreconditions.m_checkType__boolean__java_lang_String__void(
            false, message);
      }
    }
    return instance;
  }

  /**
   * Casts the provided instance to a raw JS array type. It is valid if the
   * instance is a JS array.
   * <p>
   * If the cast is invalid then an exception will be thrown otherwise the
   * provided instance is returned.
   *
   * @param {*} instance
   * @return {*}
   * @public
   */
  static $castToNative(instance) {
    Arrays.$clinit();
    InternalPreconditions.m_checkType__boolean__void(
        instance == null || Array.isArray(instance));
    return instance;
  }

  /**
   * @param {!Array<*>} obj
   * @return {!Class}
   * @public
   */
  static $getClass(obj) {
    Arrays.$clinit();
    const metadata = Arrays.$getMetadata_(obj);
    if (metadata) {
      return Class.$get(metadata.leafType, metadata.dimensionCount);
    }
    // Uninitialized arrays lack a 'leafType' but are implicitly Object[].
    return Class.$get(JavaLangObject, 1);
  }

  /**
   * @param {!Arrays.Metadata_} metadata
   * @return {!Arrays.Metadata_}
   * @private
   */
  static $createSubComponentMetadata_(metadata) {
    return Arrays.$createMetadata_(
        metadata.leafType, metadata.leafTypeIsInstance,
        metadata.dimensionCount - 1);
  }

  /**
   * @param {!Constructor} leafType
   * @param {!Function} leafTypeIsInstance
   * @param {number} dimensionCount
   * @return {!Arrays.Metadata_}
   * @private
   */
  static $createMetadata_(leafType, leafTypeIsInstance, dimensionCount) {
    return {
      leafType: leafType,
      leafTypeIsInstance: leafTypeIsInstance,
      dimensionCount: dimensionCount
    };
  }

  /**
   * @param {!Array<*>} array
   * @return {?Arrays.Metadata_}
   * @private
   */
  static $getMetadata_(array) {
    return /** @type {?} */ (array)[ARRAY_METADATA];
  }

  /**
   * Runs inline static field initializers.
   * @public
   */
  static $clinit() {
    Arrays.$clinit = function() {};
    Class = goog.module.get('java.lang.Class');
    JavaLangObject = goog.module.get('java.lang.Object');
    Objects = goog.module.get('vmbootstrap.Objects$impl');
    InternalPreconditions =
        goog.module.get('javaemul.internal.InternalPreconditions$impl');
  }
}


/**
 * A typedef for the extra properties added to new arrays which are created via
 * this class. These properties allow for  emulation of Java array semantics.
 *
 * @typedef {{
 *   leafType: !Function,
 *   leafTypeIsInstance: !Function,
 *   dimensionCount: number,
 * }}
 * @private
 */
Arrays.Metadata_;


/**
 * Exported class.
 */
exports = Arrays;
