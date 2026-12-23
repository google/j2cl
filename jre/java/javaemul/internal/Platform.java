/*
 * Copyright 2021 Google Inc.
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
package javaemul.internal;

import static javaemul.internal.InternalPreconditions.checkNotNull;

import javaemul.internal.annotations.HasNoSideEffects;
import jsinterop.annotations.JsMethod;
import jsinterop.annotations.JsPackage;
import jsinterop.annotations.JsType;

/**
 * Platform specific utilities. This class will eventually replace most of the functionalities in
 * JsUtils.
 */
public final class Platform {

  @JsMethod(namespace = JsPackage.GLOBAL)
  public static native boolean isNaN(double x);

  @JsMethod(namespace = JsPackage.GLOBAL)
  public static native boolean isFinite(double x);

  @HasNoSideEffects
  public static int floatToRawIntBits(float value) {
    DataView view = getDataView();
    view.setFloat32(0, value, /* littleEndian= */ true);
    return view.getInt32(0, /* littleEndian= */ true);
  }

  @HasNoSideEffects
  public static float intBitsToFloat(int value) {
    DataView view = getDataView();
    view.setInt32(0, value, /* littleEndian= */ true);
    return view.getFloat32(0, /* littleEndian= */ true);
  }

  @HasNoSideEffects
  public static long doubleToRawLongBits(double value) {
    DataView view = getDataView();
    view.setFloat64(0, value, /* littleEndian= */ true);
    return LongUtils.fromBits(
        view.getInt32(0, /* littleEndian= */ true), view.getInt32(4, /* littleEndian= */ true));
  }

  @HasNoSideEffects
  public static double longBitsToDouble(long value) {
    DataView view = getDataView();
    view.setInt32(0, LongUtils.getLowBits(value), /* littleEndian= */ true);
    view.setInt32(4, LongUtils.getHighBits(value), /* littleEndian= */ true);
    return view.getFloat64(0, /* littleEndian= */ true);
  }

  public static int compareDouble(double x, double y) {
    if (x < y) {
      return -1;
    }
    if (x > y) {
      return 1;
    }
    if (x == y) {
      if (x != 0) {
        return 0;
      }
      // Convert zero to +/- Infinity so we can compare.
      x = 1 / x;
      y = 1 / y;
      return x == y ? 0 : x < y ? -1 : 1;
    }
    if (isNaN(x)) {
      if (isNaN(y)) {
        return 0;
      } else {
        return 1;
      }
    } else {
      return -1;
    }
  }

  @SuppressWarnings("StringEquality")
  public static boolean objectsStringEquals(String x, String y) {
    // In JS, strings have identity equality.
    return x == y;
  }

  public static boolean isEqual(Object x, Object y) {
    return checkNotNull(x) == y;
  }

  public static boolean isEqual(Float x, Object y) {
    // Make sure Float follow the same semantic as Double for consistency.
    return (y instanceof Float)
        && Double.valueOf(x.doubleValue()).equals(((Float) y).doubleValue());
  }

  public static int hashCode(double x) {
    return (int) x;
  }

  public static int hashCode(float x) {
    return (int) x;
  }

  // Lazily initialized so Platform.$clinit stays empty and DataView/ArrayBuffer can be
  // dead-code-eliminated when bit conversions are unused.
  private static DataView dataView;

  private static DataView getDataView() {
    if (dataView == null) {
      dataView = new DataView(new ArrayBuffer(8));
    }
    return dataView;
  }

  @JsType(isNative = true, namespace = JsPackage.GLOBAL)
  private static class ArrayBuffer {
    ArrayBuffer(int size) {}
  }

  @JsType(isNative = true, namespace = JsPackage.GLOBAL)
  private static class DataView {
    DataView(ArrayBuffer buf) {}

    native int getInt32(int byteOffset, boolean littleEndian);

    native void setInt32(int byteOffset, int value, boolean littleEndian);

    native float getFloat32(int byteOffset, boolean littleEndian);

    native void setFloat32(int byteOffset, float value, boolean littleEndian);

    native double getFloat64(int byteOffset, boolean littleEndian);

    native void setFloat64(int byteOffset, double value, boolean littleEndian);
  }

  private Platform() {}
}
