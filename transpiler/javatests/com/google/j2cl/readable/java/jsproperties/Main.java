/*
 * Copyright 2017 Google Inc.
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
package jsproperties;

import jsinterop.annotations.JsProperty;

/** Tests for non native static JsProperty. */
class Foo {
  private static int f;

  @JsProperty
  public static int getA() {
    return f + 1;
  }

  @JsProperty
  public static void setA(int x) {
    f = x + 2;
  }

  @JsProperty(name = "abc")
  public static int getB() {
    return f + 3;
  }

  @JsProperty(name = "abc")
  public static void setB(int x) {
    f = x + 4;
  }
}

/** Tests for non native instance JsProperty. */
class Bar {
  private int f;

  @JsProperty private int privateField = -1;

  @JsProperty(name = "f")
  public int instanceField = 1;

  @JsProperty(name = "f")
  public static int staticFieldSameJsNameAsInstanceField = 2;

  @JsProperty
  public int getA() {
    return f + 1;
  }

  @JsProperty
  public void setA(int x) {
    f = x + 2;
  }

  @JsProperty(name = "abc")
  public int getB() {
    return f + 3;
  }

  @JsProperty(name = "abc")
  public void setB(int x) {
    f = x + 4;
  }

  @JsProperty(name = "abc")
  public static int getStaticPropertySameJsNameAsInstanceProperty() {
    return 4;
  }
}

class SubBar extends Bar {
  @Override
  public int getA() {
    return super.getA();
  }

  @Override
  public void setA(int x) {
    super.setA(x);
  }
}

/** Tests for read only JsProperty. */
class ReadOnlyJsProperty {
  @JsProperty public final int a = 1;

  @JsProperty public static final int b = 2;

  @JsProperty public final int instanceFinalField;

  @JsProperty public static final int staticFinalField = getD();

  public ReadOnlyJsProperty() {
    this.instanceFinalField = 10;
  }

  @JsProperty
  public int getC() {
    return 3;
  }

  @JsProperty
  public static int getD() {
    return 4;
  }
}

interface InterfaceWithDefaultJsProperties {
  @JsProperty
  default int getM() {
    return 3;
  }

  @JsProperty
  default void setM(int value) {}
}

class ImplementsInterfaceWithDefaultJsProperties implements InterfaceWithDefaultJsProperties {}

interface InterfaceWithStaticJsProperties {
  @JsProperty int A = 1;

  @JsProperty
  static int getB() {
    return A + 2;
  }

  @JsProperty
  static void setB(int x) {}
}

public class Main {
  public void testNativeJsProperty() {
    new FooWithNativeProperty().getA();
    FooWithNativeProperty.getB();
  }

  public void testStaticJsProperty() {
    Foo.getA();
    Foo.setA(10);
    Foo.getB();
    Foo.setB(10);

    int r = InterfaceWithStaticJsProperties.A;
    InterfaceWithStaticJsProperties.getB();
    InterfaceWithStaticJsProperties.setB(10);

    r = Bar.staticFieldSameJsNameAsInstanceField;
    r = Bar.getStaticPropertySameJsNameAsInstanceProperty();
  }

  public void testInstanceJsProperty() {
    Bar bar = new Bar();
    bar.getA();
    bar.setA(10);
    bar.getB();
    bar.setB(10);

    SubBar subBar = new SubBar();
    subBar.getA();
    subBar.setA(10);
  }

  public void testReadOnlyJsProperty() {
    ReadOnlyJsProperty readOnlyJsProperty = new ReadOnlyJsProperty();
    int r;
    r = readOnlyJsProperty.a;
    r = ReadOnlyJsProperty.b;
    r = readOnlyJsProperty.instanceFinalField;
    r = ReadOnlyJsProperty.staticFinalField;
    readOnlyJsProperty.getC();
    ReadOnlyJsProperty.getD();
  }

  public void testJavaBeanConventions() {
    JavaBeanConventions o = new JavaBeanConventions();
    int x = o.xCoord;
    int y = o.yCoord;
    o.yCoord = 10;
    boolean r = o.isReady;
    boolean v = o.isValid;
    o.isValid = true;
    boolean v2 = o.valid;
    Boolean f = o.isFoo;
  }
}

/** Tests for property naming with JavaBeans conventions. */
class JavaBeanConventions {
  @JsProperty int xCoord = 1;
  @JsProperty int yCoord = 2;
  @JsProperty boolean isReady = true;
  @JsProperty boolean isValid = false;
  @JsProperty boolean valid = true;
  @JsProperty Boolean isFoo = true;
}
