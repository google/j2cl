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
package jstypenative;

import static com.google.j2cl.integration.testing.Asserts.assertEquals;
import static com.google.j2cl.integration.testing.Asserts.assertFalse;
import static com.google.j2cl.integration.testing.Asserts.assertNotEquals;
import static com.google.j2cl.integration.testing.Asserts.assertNotNull;
import static com.google.j2cl.integration.testing.Asserts.assertNull;
import static com.google.j2cl.integration.testing.Asserts.assertThrows;
import static com.google.j2cl.integration.testing.Asserts.assertThrowsClassCastException;
import static com.google.j2cl.integration.testing.Asserts.assertTrue;
import static com.google.j2cl.integration.testing.TestUtils.isWasm;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Supplier;
import javaemul.internal.annotations.Wasm;
import jsinterop.annotations.JsFunction;
import jsinterop.annotations.JsMethod;
import jsinterop.annotations.JsNonNull;
import jsinterop.annotations.JsOverlay;
import jsinterop.annotations.JsPackage;
import jsinterop.annotations.JsProperty;
import jsinterop.annotations.JsType;

/** Tests native JsType functionality. */
public class Main {
  public static void main(String... args) {
    testClassLiterals();
    testGetClass();
    testToString();
    testHashCode();
    testEquals();
    testObjectMethodDispatch();
    testEqualityOptimization();
    testNativeEquality();
    testNativeJsTypeWithNamespace();
    testNativeJsTypeWithoutNamespace();
    testGlobalNativeJsType();
    testNativeJsTypeWithStaticInitializer();
    testNativeInnerClass();
    testCasts();
    testStar();
    testWildcard();
    testSpecialNativeInstanceOf();
    testVariableExternCollision();
    testAliasExternCollision();
    testNotNullAssertion();
    testNullPassedToGenericCode();
  }

  @JsType(isNative = true, namespace = "jstypenative")
  static class MyNativeJsType {}

  @JsType(isNative = true, namespace = "jstypenative")
  private interface MyNativeJsTypeInterface {}

  @JsType(isNative = true, namespace = JsPackage.GLOBAL, name = "Object")
  private static class NativeObject implements MyNativeJsTypeInterface {}

  @JsType(isNative = true, namespace = JsPackage.GLOBAL, name = "Object")
  private static final class FinalNativeObject implements MyNativeJsTypeInterface {}

  @JsType(isNative = true, namespace = JsPackage.GLOBAL, name = "Object")
  private interface MyNativeJsTypeInterfaceOnlyOneConcreteImplementor {}

  private static void testClassLiterals() {
    // TODO(b/301385322): Remove when class literals on native JS objects are implemented.
    if (isWasm()) {
      return;
    }
    assertEquals("<native object>", MyNativeJsType.class.getName());
    // Native classes have all the same class literal.
    assertEquals(MyNativeJsType.class, NativeObject.class);

    // native interfaces and native classes have different class literals to satisfy Java semantics
    // with respect to Class.isInterface etc.
    assertNotEquals(MyNativeJsType.class, MyNativeJsTypeInterface.class);
    // Native interfaces have all the same class literal.
    assertEquals(
        MyNativeJsTypeInterface.class, MyNativeJsTypeInterfaceOnlyOneConcreteImplementor.class);

    // Native arrays have all the same class literal, and is Object[].class.
    assertEquals(Object[].class, MyNativeJsType[].class);
    assertEquals(MyNativeJsType[].class, MyNativeJsType[].class);
    assertEquals(MyNativeJsType[].class, MyNativeJsTypeInterface[].class);
    assertEquals(MyNativeJsType[].class, MyNativeJsType[][].class);
    assertEquals(MyNativeJsType[].class, MyNativeJsTypeInterface[][].class);
  }

  private static void testGetClass() {
    // TODO(b/301385322): Remove when class literals on native JS objects are implemented.
    if (isWasm()) {
      return;
    }
    Object object = createNativeObjectWithoutToString();
    assertEquals(MyNativeJsType.class, object.getClass());

    MyNativeJsTypeInterface nativeInterface =
        (MyNativeJsTypeInterface) createNativeObjectWithoutToString();
    assertEquals(MyNativeJsType.class, nativeInterface.getClass());

    // Test that the dispatch to getClass in not messed up by incorrectly marking nativeObject1 as
    // exact and inlining Object.getClass() implementation.
    NativeObject nativeObject1 = new NativeObject();
    assertEquals(MyNativeJsType.class, nativeObject1.getClass());

    // Test that the dispatch to getClass in not messed up by incorrectly marking nativeObject2 as
    // exact and inlining Object.getClass() implementation.
    FinalNativeObject nativeObject2 = createNativeObject();
    assertEquals(MyNativeJsType.class, nativeObject2.getClass());

    assertEquals(MyNativeJsType[].class, createNativeArray().getClass());
  }

  @JsType(isNative = true, namespace = JsPackage.GLOBAL, name = "?")
  interface GenericObjectInterfaceWithObjectMethods {
    boolean equals(Object other);

    int hashCode();

    @JsNonNull
    String toString();
  }

  private static void testToString() {
    Object nativeObjectWithToString = createNativeObjectWithToString();
    // TODO(b/540445903): Consider forwarding native object methods.
    if (!isWasm()) {
      assertEquals("Native type", nativeObjectWithToString.toString());
    }

    Object nativeObjectWithoutToString = createNativeObjectWithoutToString();
    // TODO(b/540445903): Consider forwarding native object methods.
    if (!isWasm()) {
      assertEquals("[object Object]", nativeObjectWithoutToString.toString());
    }

    Object nativeArray = createNativeArray();
    // TODO(b/540445903): Consider forwarding native object methods.
    if (!isWasm()) {
      assertEquals("", nativeArray.toString());
    }

    GenericObjectInterfaceWithObjectMethods o =
        (GenericObjectInterfaceWithObjectMethods) new NativeObject();
    assertNotNull(o.toString());
  }

  @JsType(isNative = true, namespace = JsPackage.GLOBAL, name = "Object")
  private interface NativeObjectInterface {}

  private static void testHashCode() {
    // TODO(b/540445903): Consider forwarding native object methods.
    if (!isWasm()) {
      assertEquals(3, createNativeObjectWithEqualsAndHashCode(1, 3).hashCode());
    }
    NativeObjectInterface o1 = createNativeObjectWithoutEqualsAndHashCode(1, 3);
    NativeObjectInterface o2 = createNativeObjectWithoutEqualsAndHashCode(1, 3);
    assertTrue(o1.hashCode() != o2.hashCode());
    assertTrue(((Object) o1).hashCode() != ((Object) o2).hashCode());

    // Tests that hashcode is actually working through the object trampoline and
    // assumes that consecutive hashchodes are different.
    // TODO(b/540445903): uncomment when bug is fixed
    // assertFalse(createMyNativeError(3).hashCode() == new MyNativeError().hashCode());

    // GenericObjectInterfaceWithObjectMethods o =
    //     (GenericObjectInterfaceWithObjectMethods) new NativeObject();
    // TODO(b/540445903): uncomment when bug is fixed
    // assertNotNull(((Double) (double) o.hashCode()));
  }

  private static void testEquals() {
    // TODO(b/540445903): Consider forwarding native object methods.
    if (!isWasm()) {
      assertEquals(
          createNativeObjectWithEqualsAndHashCode(1, 3),
          createNativeObjectWithEqualsAndHashCode(1, 4));
      assertTrue(
          createNativeObjectWithEqualsAndHashCode(1, 3)
              .equals(createNativeObjectWithoutEqualsAndHashCode(1, 4)));
      assertTrue(
          ((Object) createNativeObjectWithEqualsAndHashCode(1, 3))
              .equals(createNativeObjectWithoutEqualsAndHashCode(1, 4)));
      assertTrue(
          new NativeClassWithoutDeclarations(3.0).equals(new NativeClassWithoutDeclarations(3.0)));
      assertFalse(
          new NativeClassWithoutDeclarations(3.0).equals(new NativeClassWithoutDeclarations(4.0)));
    }
    NativeObjectInterface o1 = createNativeObjectWithoutEqualsAndHashCode(1, 3);
    NativeObjectInterface o2 = createNativeObjectWithoutEqualsAndHashCode(1, 3);
    assertFalse(
        createNativeObjectWithoutEqualsAndHashCode(1, 4)
            .equals(createNativeObjectWithEqualsAndHashCode(1, 3)));
    assertFalse(
        ((Object) createNativeObjectWithoutEqualsAndHashCode(1, 4))
            .equals(createNativeObjectWithEqualsAndHashCode(1, 3)));
    assertFalse(o1.equals(o2));
    assertFalse(((Object) o1).equals(o2));

    // GenericObjectInterfaceWithObjectMethods o =
    //     (GenericObjectInterfaceWithObjectMethods) new NativeObject();
    // TODO(b/540445903): uncomment when bug is fixed
    // Do not change to assertEquals because we are testing the dispatch to equals().
    // assertTrue(o.equals(o));
  }

  @JsType(isNative = true, namespace = "jstypenative", name = "NativeJsTypeImplementsObjectMethods")
  static class NativeClassWithDeclarations {

    NativeClassWithDeclarations(Double number) {}

    public native boolean equals(Object other);

    public native int hashCode();

    @JsNonNull
    public native String toString();
  }

  @JsType(isNative = true, namespace = "jstypenative", name = "NativeJsTypeImplementsObjectMethods")
  static class NativeClassWithoutDeclarations {
    NativeClassWithoutDeclarations(Double number) {}
  }

  @JsType(isNative = true, namespace = "jstypenative", name = "NativeJsTypeImplementsObjectMethods")
  interface NativeInterfaceWithDeclarations {
    boolean equals(Object other);

    int hashCode();

    @JsNonNull
    String toString();
  }

  @JsType(isNative = true, namespace = "jstypenative", name = "NativeJsTypeImplementsObjectMethods")
  interface NativeInterfaceWithoutDeclarations {}

  private static void testObjectMethodDispatch() {
    NativeClassWithDeclarations nativeClassWithDeclarations = new NativeClassWithDeclarations(5.0);
    NativeClassWithoutDeclarations nativeClassWithoutDeclarations =
        new NativeClassWithoutDeclarations(5.0);

    assertTrue(nativeClassWithDeclarations.toString().contains("Native Object with value"));
    // TODO(b/540445903): Consider forwarding native object methods.
    if (!isWasm()) {
      // Do not change to assertEquals because we are testing the dispatch to equals().
      assertTrue(nativeClassWithDeclarations.equals(nativeClassWithoutDeclarations));
      assertTrue(nativeClassWithoutDeclarations.equals(nativeClassWithDeclarations));

      assertEquals(
          nativeClassWithDeclarations.toString(), nativeClassWithoutDeclarations.toString());
      assertEquals(
          nativeClassWithDeclarations.hashCode(), nativeClassWithoutDeclarations.hashCode());
    }

    NativeInterfaceWithDeclarations nativeInterfaceWithDeclarations =
        (NativeInterfaceWithDeclarations) nativeClassWithDeclarations;
    NativeInterfaceWithoutDeclarations nativeInterfaceWithoutDeclarations =
        (NativeInterfaceWithoutDeclarations) nativeClassWithoutDeclarations;

    assertTrue(nativeInterfaceWithDeclarations.toString().contains("Native Object with value"));
    // TODO(b/540445903): Consider forwarding native object methods.
    if (!isWasm()) {
      // Do not change to assertEquals because we are testing the dispatch to equals().
      assertTrue(nativeInterfaceWithDeclarations.equals(nativeInterfaceWithoutDeclarations));
      assertTrue(nativeInterfaceWithoutDeclarations.equals(nativeInterfaceWithDeclarations));

      assertEquals(
          nativeInterfaceWithDeclarations.toString(),
          nativeInterfaceWithoutDeclarations.toString());
      assertEquals(
          nativeInterfaceWithDeclarations.hashCode(),
          nativeInterfaceWithoutDeclarations.hashCode());
    }
  }

  @JsMethod(namespace = "jstypenative.helper")
  private static native FinalNativeObject createNativeObject();

  @JsMethod(namespace = "jstypenative.helper")
  private static native MyNativeJsType createNativeObjectWithToString();

  @JsMethod(namespace = "jstypenative.helper", name = "createNativeObject")
  private static native MyNativeJsType createNativeObjectWithoutToString();

  @JsMethod(namespace = "jstypenative.helper")
  private static native NativeObjectInterface createNativeObjectWithEqualsAndHashCode(int a, int b);

  @JsMethod(namespace = "jstypenative.helper")
  private static native NativeObjectInterface createNativeObjectWithoutEqualsAndHashCode(
      int a, int b);

  @JsMethod(namespace = "jstypenative.helper")
  private static native Object createNativeArray();

  @JsType(isNative = true, namespace = JsPackage.GLOBAL, name = "Object")
  static final class AnotherFinalNativeObject implements MyNativeJsTypeInterface {}

  private static boolean same(Object thisObject, Object thatObject) {
    return thisObject == thatObject;
  }

  private static void testEqualityOptimization() {
    // TODO(b/568071684): Optimize boxing for == comparisons for JS and Java types in Wasm.
    if (isWasm()) {
      return;
    }
    // Makes sure that == does not get optimized away due to static class incompatibility.

    FinalNativeObject finalNativeObject = new FinalNativeObject();

    AnotherFinalNativeObject anotherFinalNativeObject =
        (AnotherFinalNativeObject) (Object) finalNativeObject;
    // DeadCodeElimination could optimize statically to false due to type incompatibility, which
    // could happen if both variables were marked as exact.
    assertTrue(same(anotherFinalNativeObject, finalNativeObject));
  }

  private static void testNativeEquality() {
    NativeNumber n1 = new NativeNumber(1.0);
    NativeNumber n2 = new NativeNumber(1.0);
    assertTrue(n1 == n1);
    assertTrue(n1 != n2);
    assertTrue(n1 != null);

    NativeNumber n3 = getUndefinedAsNativeNumber();
    assertTrue(n3 == null);
    assertTrue(n3 != n1);

    Object o1 = n1;
    Object o2 = n2;
    assertTrue(n1 == o1);
    assertTrue(o1 == n1);
    assertTrue(n1 != o2);
    assertTrue(o2 != n1);
    assertTrue(n3 == (Object) null);
    assertTrue(n1 != new Object());

    // Comparisons involving a native type use JavaScript semantics.
    Wildcard hello = (Wildcard) (Object) "hello";
    assertTrue(hello == (Object) "hello");
    Wildcard onePointFive = (Wildcard) (Object) 1.5;
    assertTrue(onePointFive == (Object) 1.5);
    Wildcard trueValue = (Wildcard) (Object) true;
    assertTrue(trueValue == (Object) true);

    // In Wasm, each conversion of a native object to Object creates a new wrapper instance
    // (b/540448377), and == between two Object references compares the wrappers rather than
    // unwrapping to the underlying JS objects.
    // assertTrue((Object) n1 == o1);
  }

  @JsProperty(namespace = JsPackage.GLOBAL, name = "undefined")
  private static native NativeNumber getUndefinedAsNativeNumber();

  private static void testNativeJsTypeWithNamespace() {
    Foo foo = new Foo();
    assertTrue(foo.sum() == 42);
    foo.x = 50;
    foo.y = 5;
    assertTrue(foo.sum() == 55);
  }

  private static void testNativeJsTypeWithoutNamespace() {
    Bar bar = new Bar(6, 7);
    assertTrue(bar.product() == 42);
    bar.x = 50;
    bar.y = 5;
    assertTrue(bar.product() == 250);
    Bar.f = 10;
    assertTrue(Bar.f == 10);
  }

  private static void testGlobalNativeJsType() {
    NativeNumber number22 = new NativeNumber(2.2);
    Double number10base2 = NativeNumber.parseInt("10", 2);
    assertTrue(number22.toFixed().equals(number10base2.toString()));
  }

  @JsType(isNative = true, namespace = "jstypenative")
  static class NativeJsTypeWithStaticInitializationAndFieldAccess {
    @JsOverlay public static Object object = new Integer(3);
  }

  @JsType(isNative = true, namespace = "jstypenative")
  static class NativeJsTypeWithStaticInitializationAndStaticOverlayMethod {
    @JsOverlay public static Object object = new Integer(4);

    @JsOverlay
    public static Object getObject() {
      return object;
    }
  }

  @JsType(isNative = true, namespace = JsPackage.GLOBAL, name = "Object")
  static class NativeJsTypeWithStaticInitializationAndInstanceOverlayMethod {
    @JsOverlay public static Object object = new Integer(5);

    @JsOverlay
    public final Object getObject() {
      return object;
    }

    static {
      clinitCalled++;
    }
  }

  private static int clinitCalled = 0;

  private static void testNativeJsTypeWithStaticInitializer() {
    assertEquals(new Integer(3), NativeJsTypeWithStaticInitializationAndFieldAccess.object);
    assertEquals(0, clinitCalled);
    assertEquals(
        new Integer(4), NativeJsTypeWithStaticInitializationAndStaticOverlayMethod.getObject());
    assertEquals(
        new Integer(5),
        new NativeJsTypeWithStaticInitializationAndInstanceOverlayMethod().getObject());
    assertEquals(1, clinitCalled);
  }

  @JsType(isNative = true, namespace = "jstypenative", name = "MyNativeJsType")
  static class MyNativeJsTypeWithInner {
    @JsType(isNative = true)
    static class Inner {
      public int n;

      public Inner(int n) {}
    }
  }

  // This is implemented in MyNativeJsType.js on purpose to make sure that the reference to
  // the enclosing module is considered a Java type and all the scheme to avoid dependency
  // cycles is correct.
  @JsType(isNative = true, namespace = "jstypenative", name = "MyNativeJsType.Inner")
  static class MyNativeJsTypeInner {
    public MyNativeJsTypeInner(int n) {}

    @JsProperty
    public native int getN();
  }

  // TODO(b/540455028): Cannot do instanceof against native JsType in Wasm.
  @Wasm("nop")
  private static void testNativeInnerClass() {
    MyNativeJsTypeWithInner.Inner object = new MyNativeJsTypeWithInner.Inner(3);
    assertTrue(object instanceof MyNativeJsTypeWithInner.Inner);
    assertTrue((Object) object instanceof MyNativeJsTypeInner);
    assertEquals(3, object.n);
    object = (MyNativeJsTypeWithInner.Inner) (Object) new MyNativeJsTypeInner(4);
    assertEquals(4, object.n);
  }

  @JsType(namespace = JsPackage.GLOBAL, name = "HTMLElement", isNative = true)
  static class HTMLElementConcreteNativeJsType {}

  @JsType(namespace = JsPackage.GLOBAL, name = "HTMLElement", isNative = true)
  static class HTMLElementAnotherConcreteNativeJsType {}

  private static <
          NI extends MyNativeJsTypeInterface,
          NC extends HTMLElementConcreteNativeJsType,
          M extends Main,
          IT extends Main & MyNativeJsTypeInterface>
      void testCasts() {
    Object myClass;
    assertNotNull(myClass = (ElementLikeNativeInterface) createFoo());
    assertNotNull(myClass = (MyNativeJsTypeInterface) createFoo());
    assertNotNull(myClass = (NI) createFoo());
    assertNotNull(myClass = (HTMLElementConcreteNativeJsType) createNativeButton());
    assertNotNull(myClass = (NC) createNativeButton());

    assertThrowsClassCastException(() -> {
      Object unused = (HTMLElementConcreteNativeJsType) createFoo();
    });

    // Test cross cast for native types
    Object nativeButton1 = (HTMLElementConcreteNativeJsType) createNativeButton();
    Object nativeButton2 = (HTMLElementAnotherConcreteNativeJsType) nativeButton1;

    Main main = new Main();
    MyNativeJsTypeInterface nativeMain = (MyNativeJsTypeInterface) main;
    assertTrue((Main) nativeMain == main);
    assertTrue((M) nativeMain == main);
    assertTrue(nativeMain == main);
    assertTrue(passThrough(nativeMain) == main);
    // TODO(b/570233536): Uncomment when == and != with native declared types are handled in Wasm.
    // assertTrue(passThroughWithNativeBound((IT) main) == main);
    // assertTrue(passThroughWithNativeBound((IT) main) != new Main());
    NI genericNativeMain = (NI) main;
    assertTrue((Main) genericNativeMain == main);
    assertTrue((M) genericNativeMain == main);
    assertTrue(genericNativeMain == main);
    assertTrue(passThrough(genericNativeMain) == main);

    Foo foo = passThrough(new Foo());
    assertTrue(foo.sum() == 42);
    Foo[] foos = passThrough(new Foo[] {new Foo()});
    assertTrue(foos[0].sum() == 42);

    /*
     * If the optimizations are turned on, it is possible for the compiler to dead-strip the
     * variables since they are not used. Therefore the casts could potentially be stripped.
     */
    assertNotNull(myClass);
    assertNotNull(nativeButton1);
    assertNotNull(nativeButton2);
  }

  private static <T> T passThrough(T t) {
    return t;
  }

  // Returns an expression with a native declared type and a potentially non-native inferred type.
  private static <T extends MyNativeJsTypeInterface> T passThroughWithNativeBound(T t) {
    return t;
  }

  private static Object createFoo() {
    return new Foo();
  }

  @JsMethod(namespace = "jstypenative.helper")
  private static native Object createNativeButton();

  @JsType(isNative = true, namespace = JsPackage.GLOBAL, name = "*")
  interface Star {}

  private static void testStar() {
    Star star = (Star) new Object();
    assertNotNull(star);

    star = (Star) (Object) Double.valueOf(3.0);
    assertNotNull(star);
  }

  @JsType(isNative = true, namespace = JsPackage.GLOBAL, name = "?")
  interface Wildcard {}

  private static void testWildcard() {
    Wildcard wildcard = (Wildcard) new Object();
    assertNotNull(wildcard);

    wildcard = (Wildcard) (Object) Double.valueOf(3.0);
    assertNotNull(wildcard);
  }

  @JsType(isNative = true, namespace = JsPackage.GLOBAL, name = "Function")
  static class NativeFunction {}

  @JsMethod(namespace = "jstypenative.helper")
  private static native Object createFunction();

  @JsType(isNative = true, namespace = JsPackage.GLOBAL, name = "Array")
  static class NativeArray {}

  @JsType(isNative = true, namespace = JsPackage.GLOBAL, name = "Number")
  static class NativeNumber {
    public NativeNumber(double n) {}

    public static native double parseInt(String string, int base);

    public native String toFixed();
  }

  @JsMethod(namespace = "jstypenative.helper")
  private static native Object createNumber();

  @JsMethod(namespace = "jstypenative.helper")
  private static native Object createBoxedNumber();

  @JsType(isNative = true, namespace = JsPackage.GLOBAL, name = "String")
  static class NativeString {}

  @JsMethod(namespace = "jstypenative.helper")
  private static native Object createBoxedString();

  @JsFunction
  interface SomeFunctionInterface {
    void m();
  }

  static final class SomeFunction implements SomeFunctionInterface {
    public void m() {}
  }

  // TODO(b/540455028): Cannot do instanceof against native JsType in Wasm.
  @Wasm("nop")
  private static void testSpecialNativeInstanceOf() {
    Object aJsFunction = new SomeFunction();
    // True cases.
    assertTrue(aJsFunction instanceof NativeFunction);
    assertTrue(aJsFunction instanceof SomeFunctionInterface);
    assertTrue(aJsFunction instanceof NativeObject);
    // False cases.
    assertFalse(aJsFunction instanceof NativeArray);
    assertFalse(aJsFunction instanceof NativeNumber);
    assertFalse(aJsFunction instanceof NativeString);

    Object anotherFunction = createFunction();
    // True cases.
    assertTrue(anotherFunction instanceof NativeFunction);
    assertTrue(anotherFunction instanceof SomeFunctionInterface);
    assertTrue(anotherFunction instanceof NativeObject);
    // False cases.
    assertFalse(anotherFunction instanceof NativeArray);
    assertFalse(anotherFunction instanceof NativeNumber);
    assertFalse(anotherFunction instanceof NativeString);

    Object aString = "Hello";
    // True cases.
    // b/31271239: String primitives are not an instance of NativeString in JS.
    // assertTrue(aString instanceof NativeString);
    // False cases.
    assertFalse(aString instanceof NativeFunction);
    assertFalse(aString instanceof NativeObject);
    assertFalse(aString instanceof NativeArray);
    assertFalse(aString instanceof NativeNumber);

    Object aBoxedString = createBoxedString();
    // True cases.
    // Note that boxed strings are (surprisingly) not strings but objects.
    assertTrue(aBoxedString instanceof NativeObject);
    // False cases.
    assertFalse(aBoxedString instanceof NativeFunction);
    assertFalse(aBoxedString instanceof NativeArray);
    assertFalse(aBoxedString instanceof NativeNumber);
    // b/31271239: String wrapper objects ARE an instance of NativeString in JS.
    // assertFalse(aBoxedString instanceof NativeString);

    Object anArray = new String[0];
    // True cases.
    assertTrue(anArray instanceof NativeArray);
    assertTrue(anArray instanceof NativeObject);
    // False cases.
    assertFalse(anArray instanceof NativeFunction);
    assertFalse(anArray instanceof NativeNumber);
    assertFalse(anArray instanceof NativeString);

    Object aNativeArray = createNativeArray();
    // True cases.
    assertTrue(aNativeArray instanceof NativeArray);
    assertTrue(anArray instanceof NativeObject);
    // False cases.
    assertFalse(aNativeArray instanceof NativeFunction);
    assertFalse(aNativeArray instanceof NativeNumber);
    assertFalse(aNativeArray instanceof NativeString);

    Object aNumber = new Double(3);
    // True cases.
    // b/31271239: This compiles into number primitives and are not an instance of
    // NativeNumber in JS.
    // assertTrue(aNumber instanceof NativeNumber);
    // False cases.
    assertFalse(aNumber instanceof NativeArray);
    assertFalse(aNumber instanceof NativeObject);
    assertFalse(aNumber instanceof NativeFunction);
    assertFalse(aNumber instanceof NativeString);

    Object anotherNumber = createNumber();
    // True cases.
    // b/31271239: Number primitives are not an instance of NativeNumber in JS.
    // assertTrue(anotherNumber instanceof NativeNumber);
    // False cases.
    assertFalse(anotherNumber instanceof NativeArray);
    assertFalse(anotherNumber instanceof NativeObject);
    assertFalse(anotherNumber instanceof NativeFunction);
    assertFalse(anotherNumber instanceof NativeString);

    Object aBoxedNumber = createBoxedNumber();
    // True cases.
    assertTrue(aBoxedNumber instanceof NativeObject);
    // False cases.
    // b/31271239: Number wrapper objects ARE an instance of NativeNumber in JS.
    // assertFalse(aBoxedNumber instanceof NativeNumber);
    assertFalse(aBoxedNumber instanceof NativeArray);
    assertFalse(aBoxedNumber instanceof NativeFunction);
    assertFalse(aBoxedNumber instanceof NativeString);

    Object anObject = new Object();
    // True cases.
    assertTrue(anObject instanceof NativeObject);
    // False cases.
    assertFalse(anObject instanceof NativeNumber);
    assertFalse(anObject instanceof NativeArray);
    assertFalse(anObject instanceof NativeFunction);
    assertFalse(anObject instanceof NativeString);

    Object nullObject = null;

    assertFalse(nullObject instanceof NativeObject);
    assertFalse(nullObject instanceof NativeArray);
    assertFalse(nullObject instanceof NativeFunction);
    assertFalse(nullObject instanceof NativeString);
    assertFalse(nullObject instanceof NativeNumber);

    Object undefined = getUndefined();
    assertFalse(undefined instanceof NativeObject);
    assertFalse(undefined instanceof NativeArray);
    assertFalse(undefined instanceof NativeFunction);
    assertFalse(undefined instanceof NativeString);
    assertFalse(undefined instanceof NativeNumber);
  }

  @JsProperty(namespace = JsPackage.GLOBAL)
  private static native Object getUndefined();

  @SuppressWarnings("unused")
  private static void testVariableExternCollision() {
    Object Int8Array = null; // A variable name that would collide with an extern.
    assertNotNull(getInt8ArrayBytesPerElement());
  }

  @JsProperty(namespace = JsPackage.GLOBAL, name = "Int8Array.BYTES_PER_ELEMENT")
  private static native double getInt8ArrayBytesPerElement();

  private static void testAliasExternCollision() {
    Float32Array unused = new Float32Array(); // make sure it is referenced hence aliased.
    assertNotNull(getFloat32ArrayBytesPerElement());
  }

  static class Float32Array {}

  @JsProperty(namespace = JsPackage.GLOBAL, name = "Float32Array.BYTES_PER_ELEMENT")
  private static native Object getFloat32ArrayBytesPerElement();

  private static void testNotNullAssertion() {
    switchOnNativeObject(new NativeObject());
    // Use assertThrows rather than assertThrowsNullPointerException, which is a no-op in Wasm
    // because dereferencing null traps there. The not-null assertion throws a catchable
    // NullPointerException in all backends.
    assertThrows(NullPointerException.class, () -> switchOnNativeObject(null));
    assertThrows(
        NullPointerException.class, () -> switchOnNativeObject(getUndefinedAsNativeObject()));
  }

  private static void switchOnNativeObject(NativeObject o) {
    // Switches that don't handle null perform a not-null assertion on the selector.
    switch (o) {
      default:
    }
  }

  @JsProperty(namespace = JsPackage.GLOBAL, name = "undefined")
  private static native NativeObject getUndefinedAsNativeObject();

  private static <T> boolean isNull(T value) {
    return value == null;
  }

  private static class Holder<T> {
    T value;

    Holder(T value) {
      this.value = value;
    }

    void setValue(T value) {
      this.value = value;
    }
  }

  private static class NativeObjectHolder extends Holder<NativeObject> {
    NativeObjectHolder() {
      super(null);
    }
  }

  @JsType(isNative = true, namespace = JsPackage.GLOBAL, name = "Array")
  static class GenericNativeArray<T> {
    @JsOverlay
    final boolean isNullFromOverlay(T value) {
      return value == null;
    }
  }

  @JsType(isNative = true, namespace = JsPackage.GLOBAL, name = "Array")
  interface GenericNativeArrayInterface<T> {
    @JsOverlay
    default boolean isNullFromDefaultOverlay(T value) {
      return value == null;
    }
  }

  @JsMethod(namespace = "jstypenative.helper", name = "createNativeArray")
  private static native <T> GenericNativeArrayInterface<T> createGenericNativeArray();

  private static void testNullPassedToGenericCode() {
    // Null literals passed where the declared type is a type variable with a non-native bound that
    // is specialized to a native JsType. In Wasm such a type variable is represented as a Java
    // object, not as a native JS value.
    assertTrue(Main.<NativeObject>isNull(null));

    Holder<NativeObject> holder = new Holder<>(null);
    assertNull(holder.value);
    holder.value = new NativeObject();
    holder.setValue(null);
    assertNull(holder.value);
    holder.value = new NativeObject();
    holder.value = null;
    assertNull(holder.value);
    assertNull(new NativeObjectHolder().value);

    List<NativeObject> list = new ArrayList<>();
    list.add(null);
    assertNull(list.get(0));

    Supplier<NativeObject> supplier = () -> null;
    assertNull(supplier.get());

    assertTrue(new GenericNativeArray<NativeObject>().isNullFromOverlay(null));
    assertTrue(Main.<NativeObject>createGenericNativeArray().isNullFromDefaultOverlay(null));
  }
}
