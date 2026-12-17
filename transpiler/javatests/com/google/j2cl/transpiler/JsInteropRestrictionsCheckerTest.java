/*
 * Copyright 2016 Google Inc.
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
package com.google.j2cl.transpiler;

import static com.google.j2cl.transpiler.TranspilerTester.newTesterWithDefaults;

import com.google.j2cl.transpiler.TranspilerTester.TranspileResult;
import junit.framework.TestCase;

/** Tests for JsInteropRestrictionsChecker. */
public class JsInteropRestrictionsCheckerTest extends TestCase {

  public void testSystemGetPropertySucceeds() {
    assertTranspileSucceeds(
            "test.Buggy",
            """
            import jsinterop.annotations.*;
            @JsType
            class Main {
              public final static String COMPILE_TIME_CONSTANT ="constant";
              public static void main(){
                System.getProperty("java.runtime.name");
                System.getProperty("java.runtime.name","default");
                System.getProperty(COMPILE_TIME_CONSTANT);
                System.getProperty("pro"+"perty");
                System.getProperty(COMPILE_TIME_CONSTANT,"default");
              }
            }
            """)
        .assertNoWarnings();
  }

  public void testSystemGetPropertyFails() {
    assertWithInlineMessages(
        "test.Buggy",
        """
        import jsinterop.annotations.*;
        @JsType
        class Main {
          public static void main(){
            String s="property";
            System.getProperty(s);
            > Error: Method 'String System.getProperty(String)' can only take a string literal as its first parameter
          }
        }
        """);
  }

  public void testJsIgnoreSucceeds() {
    assertTranspileSucceeds(
            "test.Parent",
            """
            import jsinterop.annotations.*;
            @JsType
            public class Parent {
              @JsIgnore
              public Parent() {}

              @JsIgnore
              public int f;

              @JsIgnore
              public void m() {}
            }
            @JsType
            interface Interface {
              @JsIgnore
              void m();

              @JsIgnore
              int F = 1;
            }
            @JsType
            record RecordWithJsIgnore(@JsIgnore int x, String y) {}
            @javax.annotation.processing.Generated("com.google.auto.value.processor.AutoValueProcessor")
            class $AutoValue_Foo extends Parent {
              @JsIgnore
              @Override
              public void m() {}
            }
            @javax.annotation.processing.Generated("com.google.auto.value.extension.memoized.processor.MemoizeExtension")
            class AutoValue_Foo extends $AutoValue_Foo {
              @JsIgnore
              @Override
              public void m() {}
            }
            """)
        .assertNoWarnings();
  }

  public void testJsIgnoreFails() {
    assertWithInlineMessages(
        "test.Buggy",
        """
        import jsinterop.annotations.*;
        public class Buggy {
          @JsIgnore
          public Buggy() {}
          > Error: Non-JsType member 'Buggy()' cannot have @JsIgnore.

          @JsIgnore
          public int f;
          > Error: Non-JsType member 'Buggy.f' cannot have @JsIgnore.

          @JsIgnore
          public void m() {}
          > Error: Non-JsType member 'void Buggy.m()' cannot have @JsIgnore.
        }
        interface BuggyInterface {
          @JsIgnore
          void m();
          > Error: Non-JsType member 'void BuggyInterface.m()' cannot have @JsIgnore.

          @JsIgnore
          static final int F = 1;
          > Error: Non-JsType member 'BuggyInterface.F' cannot have @JsIgnore.
        }
        @JsEnum
        enum BuggyJsEnum {
          A, B;
          @JsIgnore
          public void m() {}
          > Error: Non-JsType member 'void BuggyJsEnum.m()' cannot have @JsIgnore.
        }
        @JsFunction
        interface BuggyJsFunction {
          @JsIgnore
          void m();
          > Error: Non-JsType member 'void BuggyJsFunction.m()' cannot have @JsIgnore.
        }
        @JsType
        class JsTypeParent {
          @JsIgnore
          public void m() {}
        }
        class SubclassOfJsType extends JsTypeParent {
          @JsIgnore
          @Override
          public void m() {}
          > Error: Non-JsType member 'void SubclassOfJsType.m()' cannot have @JsIgnore.
        }
        @JsType
        class NonPublicMembers {
          @JsIgnore
          private NonPublicMembers() {}
          > Error: Non-public member 'NonPublicMembers()' cannot have @JsIgnore.

          @JsIgnore
          private int f1;
          > Error: Non-public member 'NonPublicMembers.f1' cannot have @JsIgnore.

          @JsIgnore
          protected int f2;
          > Error: Non-public member 'NonPublicMembers.f2' cannot have @JsIgnore.

          @JsIgnore
          int f3;
          > Error: Non-public member 'NonPublicMembers.f3' cannot have @JsIgnore.

          @JsIgnore
          private void m1() {}
          > Error: Non-public member 'void NonPublicMembers.m1()' cannot have @JsIgnore.

          @JsIgnore
          protected void m2() {}
          > Error: Non-public member 'void NonPublicMembers.m2()' cannot have @JsIgnore.

          @JsIgnore
          void m3() {}
          > Error: Non-public member 'void NonPublicMembers.m3()' cannot have @JsIgnore.
        }
        @javax.annotation.processing.Generated("com.google.auto.value.processor.AutoValueProcessor")
        class AutoValue_Foo {
          @JsIgnore
          void nonPublic() {}
          > Error: Non-public member 'void AutoValue_Foo.nonPublic()' cannot have @JsIgnore.
        }
        class NonGeneratedAutoValue_Foo {
          @JsIgnore
          public void m() {}
          > Error: Non-JsType member 'void NonGeneratedAutoValue_Foo.m()' cannot have @JsIgnore.
        }
        @JsType(isNative = true)
        interface NativeInterface {
          @JsIgnore
          void n();
          > Error: Native JsType member 'void NativeInterface.n()' cannot have @JsIgnore.
        }
        @JsType(isNative = true)
        abstract class NativeBuggy {
          @JsIgnore
          public NativeBuggy() {}
          > Error: Native JsType member 'NativeBuggy()' cannot have @JsIgnore.

          @JsIgnore
          public int x;
          > Error: Native JsType member 'NativeBuggy.x' cannot have @JsIgnore.

          @JsIgnore
          public native void n();
          > Error: Native JsType member 'void NativeBuggy.n()' cannot have @JsIgnore.
        }
        """);
  }

  public void testMultipleJsMemberAnnotationsFails() {
    assertWithInlineMessages(
        "test.Buggy",
        """
        import jsinterop.annotations.*;
        public class Buggy {
          @JsIgnore @JsConstructor
          public Buggy() {}
          > Error: Member 'Buggy()' cannot have both @JsIgnore and @JsConstructor at the same time.

          @JsIgnore @JsProperty
          public int f1;
          > Error: Member 'Buggy.f1' cannot have both @JsIgnore and @JsProperty at the same time.

          @JsIgnore @JsMethod
          public void m1() {}
          > Error: Member 'void Buggy.m1()' cannot have both @JsIgnore and @JsMethod at the same time.

          @JsProperty @JsMethod
          public void m2() {}
          > Error: Member 'void Buggy.m2()' cannot have both @JsProperty and @JsMethod at the same time.

          @JsIgnore @JsProperty @JsMethod
          public void m3() {}
          > Error: Member 'void Buggy.m3()' cannot have both @JsIgnore and @JsProperty at the same time.
        }
        @JsType(isNative = true)
        class NativeBuggy {
          @JsIgnore @JsOverlay
          public final void m1() {}
          > Error: Member 'void NativeBuggy.m1()' cannot have both @JsIgnore and @JsOverlay at the same time.

          @JsProperty @JsOverlay
          public static int f1;
          > Error: Member 'NativeBuggy.f1' cannot have both @JsProperty and @JsOverlay at the same time.

          @JsMethod @JsOverlay
          public final void m2() {}
          > Error: Member 'void NativeBuggy.m2()' cannot have both @JsMethod and @JsOverlay at the same time.
        }
        """);
  }

  public void testCollidingNamePackagePrivateFails() {
    assertWithInlineMessages(
        "test.Buggy",
        """
        import jsinterop.annotations.*;
        public class Buggy {
          @JsMethod
          void m() {}
          @JsMethod
          void n() {}
        }
        """,
        "somePackage.SubBuggy",
        """
        import jsinterop.annotations.*;
        public class SubBuggy extends test.Buggy {
          @JsMethod
          void m() {}
        > Error: 'void Buggy.m()' and 'void SubBuggy.m()' cannot both use the same JavaScript name 'm'.
          @JsMethod
          public void n() {} // public but not overriding due to different packages.
        > Error: 'void Buggy.n()' and 'void SubBuggy.n()' cannot both use the same JavaScript name 'n'.
        }
        """);
  }

  public void testCollidingNameInInterfaceFails() {
    assertWithInlineMessages(
        "test.Buggy",
        """
        import jsinterop.annotations.*;
        interface Foo {
          @JsMethod(name = "doIt")
          default void maybeDoIt(Foo foo) {}
        }
        public class Buggy implements Foo {
          @JsMethod
          void doIt(Foo foo) {}
        > Error: 'void Buggy.doIt(Foo)' and 'void Foo.maybeDoIt(Foo)' cannot both use the same JavaScript name 'doIt'.
        }
        """);
  }

  public void testCollidingAccidentalOverrideConcreteMethodFails() {
    assertWithInlineMessages(
        "test.Buggy",
        """
        import jsinterop.annotations.*;
        @JsType
        interface Foo {
          void doIt(Foo foo);
        }
        @JsType
        interface Bar {
          void doIt(Bar bar);
        }
        class ParentBuggy {
          public void doIt(Foo foo) {}
          public void doIt(Bar bar) {}
        }
        public class Buggy extends ParentBuggy implements Foo, Bar {
        > Error: 'void Bar.doIt(Bar)' and 'void Foo.doIt(Foo)' cannot both use the same JavaScript name 'doIt'.
        }
        """);
  }

  public void testCollidingAccidentalOverrideAbstractMethodFails() {
    assertWithInlineMessages(
        "test.Buggy",
        """
        import jsinterop.annotations.*;
        @JsType
        interface Foo {
          void doIt(Foo foo);
        }
        @JsType
        interface Bar {
          void doIt(Bar bar);
        }
        abstract class Baz implements Foo, Bar {
          public abstract void doIt(Foo foo);
          public abstract void doIt(Bar bar);
        > Error: 'void Baz.doIt(Bar)' and 'void Baz.doIt(Foo)' cannot both use the same JavaScript name 'doIt'.
        }
        public class Buggy {}  // Unrelated class
        """);
  }

  public void testCollidingAccidentalOverrideHalfAndHalfFails() {
    assertWithInlineMessages(
        "test.Buggy",
        """
        import jsinterop.annotations.*;
        @JsType
        interface Bar {
           void doIt(Bar bar);
        }
        class ParentParent {
          public void doIt(Bar x) {}
        }
        @JsType
        class Parent extends ParentParent {
          public void doIt(String x) {}
        }
        public class Buggy extends Parent implements Bar {}
        > Error: 'void Bar.doIt(Bar)' and 'void Parent.doIt(String)' cannot both use the same JavaScript name 'doIt'.
        """);
  }

  public void testOverrideNoNameSucceeds() {
    assertTranspileSucceeds(
            "test.Buggy",
            """
            import jsinterop.annotations.*;
            class Parent {
              @JsMethod(name = "a")
              public void ma() {}
              @JsMethod(name = "b")
              public void mb() {}
            }
            @JsType
            class Child1 extends Parent {
              public void ma() {}
              public void mb() {}
            }
            class Child2 extends Parent {
              @JsMethod
              public void ma() {}
              @JsMethod
              public void mb() {}
            }
            class Child3 extends Parent {
              public void ma() {}
              public void mb() {}
            }
            @JsType
            class Child4 extends Parent {
              @JsIgnore
              public void ma() {}
              @JsIgnore
              public void mb() {}
            }
            public class Buggy extends Parent {
              Child1 c1;
              Child2 c2;
              Child3 c3;
              Child4 c4;
            }
            """)
        .assertNoWarnings();
  }

  public void testCollidingFieldsFails() {
    assertWithInlineMessages(
        "test.Buggy",
        """
        import jsinterop.annotations.*;
        public class Buggy {
          @JsProperty
          public static final int show = 0;
          @JsProperty(name = "show")
          public static final int display = 0;
        > Error: 'Buggy.display' and 'Buggy.show' cannot both use the same JavaScript name 'show'.
        }
        """);
  }

  public void testJsPropertyNonGetterStyleSucceeds() {
    assertTranspileSucceeds(
            "test.Buggy",
            """
            import jsinterop.annotations.*;
            @JsType
            public interface Buggy {
              @JsProperty(name = "x") int x();
              @JsProperty(name = "x") void x(int x);
              // Following examples start with "is" but not bean style.
              @JsProperty(name = "issue") int y();
              @JsProperty(name = "issue") void y(int y);
              @JsProperty(name = "z") int issuer();
              @JsProperty(name = "z") void issuer(int i);
              @JsProperty(name = "issuers") int issuers();
              @JsProperty(name = "issuers") void issuers(int i);
            }
            """)
        .assertNoWarnings();
  }

  public void testJsPropertyGetterStyleSucceeds() {
    assertTranspileSucceeds(
            "test.Buggy",
            """
            import jsinterop.annotations.*;
            @JsType
            public abstract class Buggy {
              @JsProperty static native int getStaticX();
              @JsProperty static native void setStaticX(int x);
              @JsProperty abstract int getX();
              @JsProperty abstract void setX(int x);
              @JsProperty abstract boolean isY();
              @JsProperty abstract void setY(boolean y);
              // Getter style with customized name becomes non getter style
              @JsProperty(name = "isEnabled") abstract int isEnabled();
            }
            """)
        .assertNoWarnings();
  }

  public void testJsPropertyIncorrectGetterStyleFails() {
    assertWithInlineMessages(
        "test.Buggy",
        """
        import jsinterop.annotations.*;
        public interface Buggy {
          @JsProperty int isX();
        > Error: JsProperty 'int Buggy.isX()' cannot have a non-boolean return.
          @JsProperty int getY(int x);
        > Error: JsProperty 'int Buggy.getY(int x)' should have a correct property accessor signature.
          @JsProperty void getZ();
        > Error: JsProperty 'void Buggy.getZ()' should have a correct property accessor signature.
          @JsProperty void setX(int x, int y);
        > Error: JsProperty 'void Buggy.setX(int x, int y)' should have a correct property accessor signature.
          @JsProperty void setY();
        > Error: JsProperty 'void Buggy.setY()' should have a correct property accessor signature.
          @JsProperty int setZ(int z);
        > Error: JsProperty 'int Buggy.setZ(int z)' should have a correct property accessor signature.
          @JsProperty static void setStatic() {}
        > Error: JsProperty 'void Buggy.setStatic()' should have a correct property accessor signature.
          @JsProperty void setW(int... z);
        > Error: JsProperty 'void Buggy.setW(int... z)' cannot have a vararg parameter.
        }
        """);
  }

  public void testJsPropertyNonGetterStyleFails() {
    assertWithInlineMessages(
        "test.Buggy",
        """
        import jsinterop.annotations.*;
        @JsType
        public interface Buggy {
          @JsProperty boolean hasX();
        > Error: JsProperty 'boolean Buggy.hasX()' should either follow Java Bean naming conventions or provide a name.
          @JsProperty int x();
        > Error: JsProperty 'int Buggy.x()' should either follow Java Bean naming conventions or provide a name.
          @JsProperty void x(int x);
        > Error: JsProperty 'void Buggy.x(int x)' should either follow Java Bean naming conventions or provide a name.
        }
        """);
  }

  public void testCollidingJsPropertiesTwoGettersFails() {
    assertWithInlineMessages(
        "test.Buggy",
        """
        import jsinterop.annotations.*;
        @JsType
        public interface Buggy {
          @JsProperty
          boolean isX();
          @JsProperty
          boolean getX();
        > Error: 'boolean Buggy.getX()' and 'boolean Buggy.isX()' cannot both use the same JavaScript name 'x'.
        }
        """);
  }

  public void testCollidingNativeJsPropertiesSucceeds() {
    assertTranspileSucceeds(
            "test.Buggy",
            """
            import jsinterop.annotations.*;
            @JsType(isNative=true)
            public class Buggy {
              @JsMethod
              public native int now();
              @JsProperty
              public native Object getNow();
              @JsMethod
              public static native int other();
              @JsProperty
              public static native Object getOther();
              @JsMethod
              public static native int another();
              @JsProperty
              public static Object another;
            }
            """)
        .assertNoWarnings();
  }

  public void testCollidingJsPropertiesTwoSettersFails() {
    assertWithInlineMessages(
        "test.Buggy",
        """
        import jsinterop.annotations.*;
        @JsType
        public interface Buggy {
          @JsProperty
          void setX(boolean x);
          @JsProperty
          void setX(int x);
        > Error: 'void Buggy.setX(boolean)' and 'void Buggy.setX(int)' cannot both use the same JavaScript name 'x'.
        }
        """);
  }

  public void testMultipleCollidingJsPropertiesFails() {
    assertWithInlineMessages(
        "test.Buggy",
        """
        import jsinterop.annotations.*;
        @JsType
        public interface Buggy {
          @JsProperty
          void setY(boolean x);
          @JsMethod(name = "y")
          void setX(boolean x);
          @JsProperty
          boolean getY();
        > Error: 'boolean Buggy.getY()', 'void Buggy.setX(boolean)' and 'void Buggy.setY(boolean)' cannot all use the same JavaScript name 'y'.
        }
        """);
  }

  public void testCollidingJsMethodAndJsPropertyGetterFails() {
    assertWithInlineMessages(
        "test.Buggy",
        """
        import jsinterop.annotations.*;
        interface IBuggy {
          @JsMethod
          boolean x(boolean foo);
          @JsProperty
          int getX();
        > Error: 'boolean IBuggy.x(boolean)' and 'int IBuggy.getX()' cannot both use the same JavaScript name 'x'.
        }
        public class Buggy implements IBuggy {
          public boolean x(boolean foo) {return false;}
          public int getX() {return 0;}
        > Error: 'boolean Buggy.x(boolean)' and 'int Buggy.getX()' cannot both use the same JavaScript name 'x'.
        }
        """);
  }

  public void testCollidingJsMethodAndJsPropertySetterFails() {
    assertWithInlineMessages(
        "test.Buggy",
        """
        import jsinterop.annotations.*;
        interface IBuggy {
          @JsMethod
          boolean x(boolean foo);
          @JsProperty
          void setX(int a);
        > Error: 'boolean IBuggy.x(boolean)' and 'void IBuggy.setX(int)' cannot both use the same JavaScript name 'x'.
        }
        public class Buggy implements IBuggy {
          public boolean x(boolean foo) {return false;}
          public void setX(int a) {}
        > Error: 'boolean Buggy.x(boolean)' and 'void Buggy.setX(int)' cannot both use the same JavaScript name 'x'.
        }
        """);
  }

  public void testCollidingPropertyAccessorsFails() {
    assertWithInlineMessages(
        "test.Buggy",
        """
        import jsinterop.annotations.*;
        public class Buggy {
          @JsProperty
          public static void setDisplay(int x) {}
          @JsProperty(name = "display")
          public static void setDisplay2(int x) {}
        > Error: 'void Buggy.setDisplay(int)' and 'void Buggy.setDisplay2(int)' cannot both use the same JavaScript name 'display'.
        }
        """);
  }

  public void testCollidingMethodsFails() {
    assertWithInlineMessages(
        "test.Buggy",
        """
        import jsinterop.annotations.*;
        public class Buggy {
          @JsMethod
          public static void show() {}
          @JsMethod(name = "show")
          public static void display() {}
        > Error: 'void Buggy.display()' and 'void Buggy.show()' cannot both use the same JavaScript name 'show'.
        }
        """);
  }

  public void testCollidingMethodToPropertyAccessorFails() {
    assertWithInlineMessages(
        "test.Buggy",
        """
        import jsinterop.annotations.*;
        public class Buggy {
          @JsProperty
          public static void setShow(int x) {}
          @JsMethod
          public static void show() {}
        > Error: 'void Buggy.setShow(int)' and 'void Buggy.show()' cannot both use the same JavaScript name 'show'.
        }
        """);
  }

  public void testCollidingMethodToFieldFails() {
    assertWithInlineMessages(
        "test.Buggy",
        """
        import jsinterop.annotations.*;
        public class Buggy {
          @JsMethod
          public static void show() {}
          @JsProperty
          public static final int show = 0;
        > Error: 'Buggy.show' and 'void Buggy.show()' cannot both use the same JavaScript name 'show'.
        }
        """);
  }

  public void testCollidingMethodToFieldJsTypeFails() {
    assertWithInlineMessages(
        "test.Buggy",
        """
        import jsinterop.annotations.*;
        @JsType
        public class Buggy {
          public void show() {}
          public final int show = 0;
        > Error: 'Buggy.show' and 'void Buggy.show()' cannot both use the same JavaScript name 'show'.
        }
        """);
  }

  public void testCollidingJsMethodWithObjectMethod() {
    assertWithInlineMessages(
        "test.Buggy",
        """
        import jsinterop.annotations.*;
        interface Buggy {
          @JsMethod(name = "equals")
          boolean notEquals(Object o);
        > Error: 'boolean Buggy.notEquals(Object)' and 'boolean Object.equals(Object)' cannot both use the same JavaScript name 'equals'.
        }
        """);
  }

  public void testCollidingMethodToMethodJsTypeFails() {
    assertWithInlineMessages(
        "test.Buggy",
        """
        import jsinterop.annotations.*;
        @JsType
        public class Buggy {
          public void show(int x) {}
          public void show() {}
        > Error: 'void Buggy.show()' and 'void Buggy.show(int)' cannot both use the same JavaScript name 'show'.
        }
        """);
  }

  public void testValidCollidingSubclassMembersSucceeds() {
    assertTranspileSucceeds(
            "test.NonJsTypeSubclass",
            """
            import jsinterop.annotations.*;
            @JsType
            class JsTypeParent {
              JsTypeParent() {}
              public int foo = 55;
              public void bar() {}
            }
            public class NonJsTypeSubclass extends JsTypeParent {
              public int foo = 110;
              public int bar = 110;
              public void foo(int a) {}
              public void bar(int a) {}
            }
            class PlainJavaParent {
              public int foo = 55;
              public void foo() {}
            }
            @JsType
             class AJsTypeSubclass extends PlainJavaParent {
              public int foo = 110;
            }
            @JsType
            class AnotherJsTypeSubclass extends PlainJavaParent {
              public void foo(int a) {}
            }
            """)
        .assertNoWarnings();
  }

  public void testCollidingSubclassMembersJsTypeFails() {
    assertWithInlineMessages(
        "test.Buggy",
        """
        import jsinterop.annotations.*;
        @JsType
        class ParentBuggy {
          public int foo = 55;
        }
        @JsType
        public class Buggy extends ParentBuggy {
          public int foo = 110;
        > Error: 'Buggy.foo' and 'ParentBuggy.foo' cannot both use the same JavaScript name 'foo'.
        }
        @JsType
        class OtherBuggy extends ParentBuggy {
          public void foo(int a) {}
        > Error: 'ParentBuggy.foo' and 'void OtherBuggy.foo(int)' cannot both use the same JavaScript name 'foo'.
        }
        """);
  }

  public void testCollidingSubclassMethodToMethodInterfaceJsTypeFails() {
    assertWithInlineMessages(
        "test.Buggy",
        """
        import jsinterop.annotations.*;
        @JsType
        interface IBuggy1 {
          void show();
        }
        @JsType
        interface IBuggy2 {
          void show(boolean b);
        }
        public class Buggy implements IBuggy1 {
          public void show() {}
        }
        class Buggy2 extends Buggy implements IBuggy2 {
          public void show(boolean b) {}
        > Error: 'void Buggy.show()' and 'void Buggy2.show(boolean)' cannot both use the same JavaScript name 'show'.
        }
        interface IBuggy3 {
          @JsMethod(name = "display")
          void show(boolean b);
        }
        class Buggy3 implements IBuggy2, IBuggy3 {
          public void show(boolean b) {}
        > Error: 'void Buggy3.show(boolean)' cannot be assigned JavaScript name 'display' that is different from the JavaScript name of a method it overrides ('void IBuggy2.show(boolean)' with JavaScript name 'show').
        }
        class Main {
          public static void main() {
            Object o;
            // TODO(b/71911586): This lambda should be rejected but it is not.
            o = (IBuggy2 & IBuggy3) (b) -> {};
          }
        }
        """);
  }

  public void testRenamedSubclassMethodToBridgeSucceeds() {
    assertTranspileSucceeds(
            "test.Buggy",
            """
            import jsinterop.annotations.*;
            public class Buggy<T> {
              @JsMethod
              public void show(T t) {}
              @JsMethod(name = "display")
              public void show(String s) {}
            }
            class SubBuggy extends Buggy<String> {
              public void show(String s) {}
            }
            """)
        .assertNoWarnings();
  }

  public void testCollidingSubclassMethodToMethodJsTypeFails() {
    assertWithInlineMessages(
        "test.Buggy",
        """
        import jsinterop.annotations.*;
        @JsType
        class ParentBuggy {
          public void foo() {}
        }
        @JsType
        public class Buggy extends ParentBuggy {
          public void foo(int a) {}
        > Error: 'void Buggy.foo(int)' and 'void ParentBuggy.foo()' cannot both use the same JavaScript name 'foo'.
        }
        """);
  }

  public void testCollidingJsMethodToJsPropertyFails() {
    assertWithInlineMessages(
        "test.Buggy",
        """
        import jsinterop.annotations.*;
        class ParentBuggy {
          @JsMethod boolean foo() { return false; }
          @JsProperty boolean getBar() { return false; }
          @JsProperty @JsMethod boolean getBax() { return false; }
        > Error: Member 'boolean ParentBuggy.getBax()' cannot have both @JsProperty and @JsMethod at the same time.
          @JsProperty boolean getBlah() { return false; }
          @JsMethod(name = "bleh") boolean getBleh() { return false; }
        }
        public class Buggy extends ParentBuggy {
          @JsProperty boolean getFoo() { return false; }
        > Error: 'boolean Buggy.getFoo()' and 'boolean ParentBuggy.foo()' cannot both use the same JavaScript name 'foo'.
          @JsMethod boolean bar() { return false; }
        > Error: 'boolean Buggy.bar()' and 'boolean ParentBuggy.getBar()' cannot both use the same JavaScript name 'bar'.
          @JsProperty boolean getBleh() { return false; }
        > Error: JsProperty 'boolean Buggy.getBleh()' cannot override JsMethod 'boolean ParentBuggy.getBleh()'.
          @JsMethod(name = "blah") boolean getBlah() { return false; }
        > Error: JsMethod 'boolean Buggy.getBlah()' cannot override JsProperty 'boolean ParentBuggy.getBlah()'.
        }
        """);
  }

  public void testCollidingSubclassMethodToMethodTwoLayerInterfaceJsTypeFails() {
    assertWithInlineMessages(
        "test.Buggy",
        """
        import jsinterop.annotations.*;
        @JsType
        interface IParentBuggy1 {
          void show();
        }
        interface IBuggy1 extends IParentBuggy1 {
        }
        @JsType
        interface IParentBuggy2 {
          void show(boolean b);
        }
        interface IBuggy2 extends IParentBuggy2 {
        }
        public class Buggy implements IBuggy1 {
          public void show() {}
        }
        class Buggy2 extends Buggy implements IBuggy2 {
          public void show(boolean b) {}
        > Error: 'void Buggy.show()' and 'void Buggy2.show(boolean)' cannot both use the same JavaScript name 'show'.
        }
        """);
  }

  public void testNonCollidingSyntheticBridgeMethodSucceeds() {
    assertTranspileSucceeds(
            "test.Buggy",
            """
            import jsinterop.annotations.*;
            interface Comparable<T> {
              int compareTo(T other);
            }
            @JsType
            class Enum<E extends Enum<E>> implements Comparable<E> {
              public int compareTo(E other) {return 0;}
            }
            public class Buggy {}
            """)
        .assertNoWarnings();
  }

  public void testCollidingSyntheticBridgeMethodSucceeds() {
    assertTranspileSucceeds(
            "test.Buggy",
            """
            import jsinterop.annotations.*;
            @JsType
            interface Comparable<T> {
              int compareTo(T other);
            }
            @JsType
            class Enum<E extends Enum<E>> implements Comparable<E> {
              public int compareTo(E other) {return 0;}
            }
            public class Buggy {}
            """)
        .assertNoWarnings();
  }

  public void testSpecializeReturnTypeInImplementorSucceeds() {
    assertTranspileSucceeds(
            "test.Buggy",
            """
            import jsinterop.annotations.*;
            @JsType
            interface I {
              I m();
            }
            @JsType
            class Buggy implements I {
              public Buggy m() { return null; }
            }
            """)
        .assertNoWarnings();
  }

  public void testSpecializeReturnTypeInSubclassSucceeds() {
    assertTranspileSucceeds(
            "test.Buggy",
            """
            import jsinterop.annotations.*;
            @JsType
            class S {
              public S m() { return null; }
            }
            @JsType
            public class Buggy extends S {
              public Buggy m() { return null; }
            }
            """)
        .assertNoWarnings();
  }

  public void testCollidingTwoLayerSubclassFieldToFieldJsTypeFails() {
    assertWithInlineMessages(
        "test.Buggy",
        """
        import jsinterop.annotations.*;
        @JsType
        class ParentParentBuggy {
          protected ParentParentBuggy() {}
          public int foo = 55;
        }
        class ParentBuggy extends ParentParentBuggy {
          public int foo = 55;
        }
        @JsType
        public class Buggy extends ParentBuggy {
          public int foo = 110;
        > Error: 'Buggy.foo' and 'ParentParentBuggy.foo' cannot both use the same JavaScript name 'foo'.
        }
        """);
  }

  public void testShadowedSuperclassJsMethodFails() {
    assertWithInlineMessages(
        "test.Buggy",
        """
        import jsinterop.annotations.*;
        class ParentBuggy {
          @JsMethod private void foo() {}
        }
        public class Buggy extends ParentBuggy {
          @JsMethod private void foo() {}
        > Error: 'void Buggy.foo()' and 'void ParentBuggy.foo()' cannot both use the same JavaScript name 'foo'.
        }
        """);
  }

  public void testRenamedSuperclassJsMethodFails() {
    assertWithInlineMessages(
        "test.Buggy",
        """
        import jsinterop.annotations.*;
        @JsType
        class ParentBuggy {
          ParentBuggy() {}
          public void foo() {}
        }
        public class Buggy extends ParentBuggy {
          @JsMethod(name = "bar") public void foo() {}
        > Error: 'void Buggy.foo()' cannot be assigned JavaScript name 'bar' that is different from the JavaScript name of a method it overrides ('void ParentBuggy.foo()' with JavaScript name 'foo').
        }
        """);
  }

  public void testRenamedSuperInterfaceJsMethodFails() {
    assertWithInlineMessages(
        "test.Buggy",
        """
        import jsinterop.annotations.*;
        @JsType
        interface ParentBuggy {
          void foo();
        }
        public interface Buggy extends ParentBuggy {
          @JsMethod(name = "bar") void foo();
        > Error: 'void Buggy.foo()' cannot be assigned JavaScript name 'bar' that is different from the JavaScript name of a method it overrides ('void ParentBuggy.foo()' with JavaScript name 'foo').
        }
        """);
  }

  public void testAccidentallyRenamedSuperInterfaceJsMethodFails() {
    assertWithInlineMessages(
        "test.Buggy",
        """
        import jsinterop.annotations.*;
        @JsType
        interface InterfaceExposingFooAsFoo {
          void foo();
        }
        @JsType
        class ParentExposingFooAsBar {
          @JsMethod(name = "bar") public void foo() {}
        }
        class ChildAccidentallyOverridingFoo extends ParentExposingFooAsBar implements InterfaceExposingFooAsFoo {
        > Error: 'void ParentExposingFooAsBar.foo()' cannot be assigned JavaScript name 'bar' (exposed by test.ChildAccidentallyOverridingFoo) that is different from the JavaScript name of a method it overrides ('void InterfaceExposingFooAsFoo.foo()' with JavaScript name 'foo').
        }
        // The following works because there is no accidental override.
        class NoAccidentalOverride extends ChildAccidentallyOverridingFoo implements InterfaceExposingFooAsFoo {
        }
        interface InterfaceExposingM {
          @JsMethod
          void m();
          void n();
        }
        interface InterfaceExposingN {
          void m();
          @JsMethod
          void n();
        }
        class ParentExposingRenamedMAndN {
          @JsMethod(name = "mm")
          public void m() {}
          @JsMethod(name = "nn")
          public void n() {}
        }
        class ChildAccidentallyOverridingMAndN extends ParentExposingRenamedMAndN implements InterfaceExposingM, InterfaceExposingN {
        > Error: 'void ParentExposingRenamedMAndN.m()' cannot be assigned JavaScript name 'mm' (exposed by test.ChildAccidentallyOverridingMAndN) that is different from the JavaScript name of a method it overrides ('void InterfaceExposingM.m()' with JavaScript name 'm').
        > Error: 'void ParentExposingRenamedMAndN.n()' cannot be assigned JavaScript name 'nn' (exposed by test.ChildAccidentallyOverridingMAndN) that is different from the JavaScript name of a method it overrides ('void InterfaceExposingN.n()' with JavaScript name 'n').
        }
        // Test when there is a conflict between 2 interfaces.
        @JsType
        interface InterfaceExposingFooAsBar {
          @JsMethod(name = "bar")
          void foo();
        }
        class ParentNotExposingFoo {
          public void foo() {}
        }
        class ChildAccidentallyOverridingFooMultipleInterfaces extends ParentNotExposingFoo implements InterfaceExposingFooAsFoo, InterfaceExposingFooAsBar {
        > Error: 'void ChildAccidentallyOverridingFooMultipleInterfaces.foo()' cannot be assigned JavaScript name 'bar' (inherited from test.InterfaceExposingFooAsBar) that is different from the JavaScript name of a method it overrides ('void InterfaceExposingFooAsFoo.foo()' with JavaScript name 'foo').
        }
        """);
  }

  public void testRenamedSuperclassJsPropertyFails() {
    assertWithInlineMessages(
        "test.Buggy",
        """
        import jsinterop.annotations.*;
        class ParentBuggy {
          @JsProperty public int getFoo() { return 0; }
        }
        public class Buggy extends ParentBuggy {
          @JsProperty(name = "bar") public int getFoo() { return 0; }
        > Error: 'int Buggy.getFoo()' cannot be assigned JavaScript name 'bar' that is different from the JavaScript name of a method it overrides ('int ParentBuggy.getFoo()' with JavaScript name 'foo').
        }
        """);
  }

  public void testRenamedObjectMethodFails() {
    assertWithInlineMessages(
        "test.Buggy",
        """
        import jsinterop.annotations.*;
        interface Interface {
          @JsMethod(name = "eq") boolean equals(Object other);
        > Error: 'boolean Interface.equals(Object)' cannot be assigned JavaScript name 'eq' that is different from the JavaScript name of a method it overrides ('boolean Object.equals(Object)' with JavaScript name 'equals').
        }
        public class Buggy  {
          @JsMethod(name = "hash") public int hashCode() {
        > Error: 'int Buggy.hashCode()' cannot be assigned JavaScript name 'hash' that is different from the JavaScript name of a method it overrides ('int Object.hashCode()' with JavaScript name 'hashCode').
            return 0;
          }
        }
        """);
  }

  public void testObjectMethodBecomesJsPropertyFails() {
    assertWithInlineMessages(
        "test.Buggy",
        """
        import jsinterop.annotations.*;
        interface Interface {
          @JsProperty(name = "string") String toString();
        > Error: JsProperty 'String Interface.toString()' cannot override JsMethod 'String Object.toString()'.
        }
        public class Buggy  {
          @JsProperty(name = "hash") public int hashCode() {
          > Error: JsProperty 'int Buggy.hashCode()' cannot override JsMethod 'int Object.hashCode()'.
            return 0;
          }
        }
        """);
  }

  public void testJsPropertyDifferentFlavourInSubclassFails() {
    assertWithInlineMessages(
        "test.Buggy",
        """
        import jsinterop.annotations.*;
        @JsType
        class ParentBuggy {
          ParentBuggy() {}
          @JsProperty public boolean isFoo() { return false; }
        }
        public class Buggy extends ParentBuggy {
          @JsProperty public boolean getFoo() { return false;}
        > Error: 'boolean Buggy.getFoo()' and 'boolean ParentBuggy.isFoo()' cannot both use the same JavaScript name 'foo'.
        }
        """);
  }

  public void testConsistentPropertyTypeSucceeds() {
    assertTranspileSucceeds(
            "test.Buggy",
            """
            import jsinterop.annotations.*;
            @JsType
            interface IBuggy {
              @JsProperty
              public int getFoo();
              @JsProperty
              public void setFoo(int value);
            }
            public class Buggy implements IBuggy {
              public int getFoo() {return 0;}
              public void setFoo(int value) {}
            }
            """)
        .assertNoWarnings();
  }

  public void testInconsistentGetSetPropertyTypeFails() {
    assertWithInlineMessages(
        "test.Buggy",
        """
        import jsinterop.annotations.*;
        @JsType
        interface IBuggy {
          @JsProperty
          public int getFoo();
          @JsProperty
          public void setFoo(Integer value);
        > Error: JsProperty setter 'void IBuggy.setFoo(Integer)' and getter 'int IBuggy.getFoo()' cannot have inconsistent types.
        }
        public class Buggy implements IBuggy {
          public int getFoo() {return 0;}
          public void setFoo(Integer value) {}
        > Error: JsProperty setter 'void Buggy.setFoo(Integer)' and getter 'int Buggy.getFoo()' cannot have inconsistent types.
        }
        """);
  }

  public void testInconsistentIsSetPropertyTypeFails() {
    assertWithInlineMessages(
        "test.Buggy",
        """
        import jsinterop.annotations.*;
        @JsType
        interface IBuggy {
          @JsProperty
          public boolean isFoo();
          @JsProperty
          public void setFoo(Object value);
        > Error: JsProperty setter 'void IBuggy.setFoo(Object)' and getter 'boolean IBuggy.isFoo()' cannot have inconsistent types.
        }
        public class Buggy implements IBuggy {
          public boolean isFoo() {return false;}
          public void setFoo(Object value) {}
        > Error: JsProperty setter 'void Buggy.setFoo(Object)' and getter 'boolean Buggy.isFoo()' cannot have inconsistent types.
        }
        """);
  }

  public void testJsPropertySuperCallSucceeds() {
    assertTranspileSucceeds(
            "test.Buggy",
            """
            import jsinterop.annotations.*;
            @JsType class Super {
              @JsProperty public int getX() { return 5; }
            }
            @JsType public class Buggy extends Super {
              public int m() { return super.getX(); }
            }
            """)
        .assertNoWarnings();
  }

  public void testJsPropertyOnStaticMethodSucceeds() {
    assertTranspileSucceeds(
            "test.Buggy",
            """
            import jsinterop.annotations.*;
            @JsType public class Buggy {
              @JsProperty public static int getX() { return 0; }
            }
            """)
        .assertNoWarnings();
  }

  public void testJsPropertyCallSucceeds() {
    assertTranspileSucceeds(
            "test.Buggy",
            """
            import jsinterop.annotations.*;
            @JsType class Super {
              @JsProperty public int getX() { return 5; }
            }
            @JsType public class Buggy extends Super {
              public int m() { return getX(); }
            }
            """)
        .assertNoWarnings();
  }

  public void testJsPropertyAccidentalSuperCallSucceeds() {
    assertTranspileSucceeds(
            "test.Buggy",
            """
            import jsinterop.annotations.*;
            @JsType class Super {
              @JsProperty public int getX() { return 5; }
            }
            @JsType interface Interface {
              @JsProperty int getX();
            }
            @JsType public class Buggy extends Super implements Interface {
            }
            """)
        .assertNoWarnings();
  }

  public void testJsPropertyOverrideSucceeds() {
    assertTranspileSucceeds(
            "test.Buggy",
            """
            import jsinterop.annotations.*;
            @JsType class Super {
              @JsProperty public void setX(int x) {  }
              @JsProperty public int getX() { return 5; }
            }
            @JsType public class Buggy extends Super {
              @JsProperty public void setX(int x) {  }
            }
            class OverrideWithoutJsType extends Super {
              @JsProperty public void setX(int x) {  }
            }
            class OverrideWithoutJsPropertyNorJsType extends Super {
              public void setX(int x) {  }
            }
            @JsType class OverrideWithoutJsProperty extends Super {
              public void setX(int x) {  }
            }
            """)
        .assertNoWarnings();
  }

  public void testMixingJsMethodJsPropertyFails() {
    assertWithInlineMessages(
        "test.Buggy",
        """
        import jsinterop.annotations.*;
        class Super {
          @JsMethod public int getY() { return 5; }
          @JsProperty public void setX(int x) {}
          @JsProperty(name = "setZ")  public void setZ(int z) {}
        }
        public class Buggy extends Super {
          @JsProperty(name = "getY") public int getY() { return 6; }
          > Error: JsProperty 'int Buggy.getY()' cannot override JsMethod 'int Super.getY()'.
          @JsMethod public void setX(int x) {  }
          > Error: JsMethod 'void Buggy.setX(int)' cannot override JsProperty 'void Super.setX(int)'.
          @JsMethod public void setZ(int z) {}
          > Error: JsMethod 'void Buggy.setZ(int)' cannot override JsProperty 'void Super.setZ(int)'.
        }
        """);
  }

  public void testAccidentalOverrideMixingJsMethodJsPropertyFails() {
    assertWithInlineMessages(
        "test.Buggy",
        """
        import jsinterop.annotations.*;
        interface InterfaceExposingGetStringAsMethod {
          @JsMethod
          String getString();
        }
        class ParentExposingGetStringAsProperty {
          @JsProperty
          public String getString() {
            return "C1.get";
          }
        }
        class ChildAccidentallyOverriddingGetString extends ParentExposingGetStringAsProperty implements InterfaceExposingGetStringAsMethod {
        > Error: JsProperty 'String ParentExposingGetStringAsProperty.getString()' (exposed by test.ChildAccidentallyOverriddingGetString) cannot override JsMethod 'String InterfaceExposingGetStringAsMethod.getString()'.
        }
        // Test when there is a conflict between 2 interfaces.
        interface InterfaceExposingGetStringAsProperty {
          @JsProperty
          String getString();
        }
        class ParentNotExposingGetString {
          public String getString() {
            return "C2.get";
          }
        }
        class ChildAccidentallyOverridingGetStringMultipleInterfaces extends ParentNotExposingGetString implements InterfaceExposingGetStringAsMethod, InterfaceExposingGetStringAsProperty {
        > Error: JsMethod 'String ChildAccidentallyOverridingGetStringMultipleInterfaces.getString()' (inherited from test.InterfaceExposingGetStringAsMethod) cannot override JsProperty 'String InterfaceExposingGetStringAsProperty.getString()'.
        }
        """);
  }

  public void testJsMethodOverrideWithDifferentVarargsFails() {
    assertWithInlineMessages(
        "test.Buggy",
        """
        import jsinterop.annotations.*;
        class Parent {
          @JsMethod
          public void m(String[] values) {}
          @JsMethod
          public void n(String... values) {}
        }
        class Buggy extends Parent {
          public void m(String... values) {}
        > Error: JsMethod 'void Buggy.m(String...)' cannot override JsMethod 'void Parent.m(String[])' with a different varargs signature.
          public void n(String[] values) {}
        > Error: JsMethod 'void Buggy.n(String[])' cannot override JsMethod 'void Parent.n(String...)' with a different varargs signature.
        }
        interface VarargsInterface {
          @JsMethod
          void m(String... values);
        }
        class ParentNotExposingM {
          public void m(String[] values) {}
        }
        class ChildAccidentallyOverridingM extends ParentNotExposingM implements VarargsInterface {
        > Error: JsMethod 'void ChildAccidentallyOverridingM.m(String[])' (inherited from test.ParentNotExposingM) cannot override JsMethod 'void VarargsInterface.m(String...)' with a different varargs signature.
        }
        """);
  }

  // GWT enforces some restriction on JSNI JsMethods. In J2CL,  JSNI is just a comment and no test
  // should fail for JSNI reasons.
  public void testJsMethodJSNIVarargsSucceeds() {
    assertTranspileSucceeds(
            "test.Buggy",
            """
            import jsinterop.annotations.*;
            public class Buggy {
              @JsMethod public native void m(int i, int... z) /*-{ return arguments[i]; }-*/;
              // The next method fails in GWT but should not fail in J2CL.
              @JsMethod public native void n(int i, int... z) /*-{ return z[0];}-*/;
            }

            """)
        .assertNoWarnings();
  }

  public void testMultiplePrivateConstructorsSucceeds() {
    assertTranspileSucceeds(
            "test.Buggy",
            """
            import jsinterop.annotations.*;
            @JsType
            public class Buggy {
              private Buggy() {}
              private Buggy(int a) {}
            }
            """)
        .assertNoWarnings();
  }

  public void testJsConstructorSubclassSucceeds() {
    newTesterWithDefaults()
        .addCompilationUnit(
            "test.Buggy",
            """
            import jsinterop.annotations.*;
            @JsType
            public class Buggy {
              public Buggy() {}
              @JsIgnore
              public Buggy(int a) {
                this();
              }
              public void m() {
                new Buggy() {};
                class LocalBuggy extends Buggy {
                  @JsConstructor
                  public LocalBuggy() {}
                }
              }
            }
            class SubBuggy extends Buggy {
              public SubBuggy() { this(1);}
              @JsConstructor
              public SubBuggy(int a) { super();}
            }
            @JsType
            class JsSubBuggy extends Buggy {
              @JsIgnore
              public JsSubBuggy() { this(1);}
              public JsSubBuggy(int a) { super();}
            }
            @JsType (isNative = true)
            class NativeBuggy {
              public NativeBuggy() {}
              public NativeBuggy(int a) {}
            }
            @JsType (isNative = true)
            class NativeSubNativeBuggy extends NativeBuggy {
              public NativeSubNativeBuggy() { super(1); }
              public NativeSubNativeBuggy(int a) { super();}
            }
            class SubNativeBuggy extends NativeBuggy {
              @JsConstructor
              public SubNativeBuggy() { super(1);}
              public SubNativeBuggy(int a) { this(); }
            }
            @JsType
            class ExplicitSubImplicitSuper extends ImplicitSubNativeSuper {
              public ExplicitSubImplicitSuper() { super(); }
            }
            """)
        .addCompilationUnit(
            "test.ImplicitConstructor",
            """
            import jsinterop.annotations.*;
            @JsType
            public class ImplicitConstructor extends Buggy {
            }
            """)
        .addCompilationUnit(
            "test.SubImplicitConstructor",
            """
            import jsinterop.annotations.*;
            @JsType
            public class SubImplicitConstructor extends ImplicitConstructor {
            }
            """)
        .addCompilationUnit(
            "test.ImplicitSubImplicitSuper",
            """
            import jsinterop.annotations.*;
            @JsType
            public class ImplicitSubImplicitSuper extends ImplicitSubNativeSuper {
            }
            """)
        .addCompilationUnit(
            "test.ImplicitSubNativeSuper",
            """
            import jsinterop.annotations.*;
            @JsType
            public class ImplicitSubNativeSuper extends NativeBuggy {
            }
            """)
        .addCompilationUnit(
            "test.ImplicitSubExplicitSuper",
            """
            import jsinterop.annotations.*;
            @JsType
            public class ImplicitSubExplicitSuper extends ExplicitSubImplicitSuper {
            }
            """)
        .addCompilationUnit(
            "otherpkg.SuperVarargsJsConstructor",
            """
            import jsinterop.annotations.*;
            public class SuperVarargsJsConstructor {
              SuperVarargsJsConstructor() { this(1); }
              @JsConstructor
              public SuperVarargsJsConstructor(int... a) {}
            }
            """)
        .addCompilationUnit(
            "test.SubVarargsJsConstructor",
            """
            import jsinterop.annotations.*;
            import otherpkg.SuperVarargsJsConstructor;
            @JsType
            public class SubVarargsJsConstructor extends SuperVarargsJsConstructor {
            }
            """)
        .assertTranspileSucceeds();
  }

  public void testJsConstructorBadSubclassFails() {
    assertWithInlineMessages(
        "test.Buggy",
        """
        import jsinterop.annotations.*;
        @JsType
        class BuggyJsType {
          public BuggyJsType() {}
          @JsIgnore
          public BuggyJsType(int a) { this(); }
          public void m() {
            new BuggyJsType(2) {};
          > Error: JsConstructor '<anonymous> extends BuggyJsType(int)' can only delegate to super JsConstructor 'BuggyJsType()'.
            class LocalBuggy extends BuggyJsType {
              @JsConstructor
              public LocalBuggy() { super(3); }
            > Error: JsConstructor 'LocalBuggy()' can only delegate to super JsConstructor 'BuggyJsType()'.
            }
          }
        }
        public class Buggy extends BuggyJsType {
          > Error: Class 'Buggy' should have a JsConstructor.
          public Buggy() {}
          public Buggy(int a) { super(a); }
        }
        class SubBuggyJsType extends BuggyJsType {
          // Correct: one JsConstructor delegating to the super JsConstructor.
          public SubBuggyJsType() { this(1); }
          @JsConstructor
          public SubBuggyJsType(int a) { super(); }
        }
        class BadImplicitConstructor extends SubBuggyJsType {
        > Error: Class 'BadImplicitConstructor' should have a JsConstructor.
        }
        class SubSubBuggyJsType extends SubBuggyJsType {
          public SubSubBuggyJsType() { this(1);}
          @JsConstructor
          public SubSubBuggyJsType(int a) { super(); }
        > Error: JsConstructor 'SubSubBuggyJsType(int)' can only delegate to super JsConstructor 'SubBuggyJsType(int)'.
        }
        class OtherSubBuggyJsType extends BuggyJsType {
        > Error: JsConstructor 'OtherSubBuggyJsType(int)' can be a JsConstructor only if all other constructors in the class delegate to it.
          public OtherSubBuggyJsType() { super();}
          @JsConstructor
          public OtherSubBuggyJsType(int a) { this(); }
        }
        class AnotherSubBuggyJsType extends BuggyJsType {
        > Error: More than one JsConstructor exists for 'AnotherSubBuggyJsType'.
          @JsConstructor
          public AnotherSubBuggyJsType() { super();}
          @JsConstructor
          public AnotherSubBuggyJsType(int a) { this(); }
        }
        // TODO(b/129550499): The following class should be fine because only the JsConstructor
        // delegates to super. However the normalization pass does not handle those cases
        // correctly.
        class DelegatingConstructorChain extends BuggyJsType {
        > Error: Constructor 'DelegatingConstructorChain(int a, int b)' should delegate to the JsConstructor 'DelegatingConstructorChain()'. (b/129550499)
          @JsConstructor
          public DelegatingConstructorChain() { super();}
          public DelegatingConstructorChain(int a) { this(); }
          public DelegatingConstructorChain(int a, int b) { this(a); }
        }
        @JsType(isNative=true) class NativeType {
          NativeType() { }
          NativeType(int i) { }
        }
        class SomeClass2 extends NativeType {
        > Error: Class 'SomeClass2' should have a JsConstructor.
        }
        """,
        "otherpkg.SuperPackagePrivateJsConstructor",
        """
        import jsinterop.annotations.*;
        public class SuperPackagePrivateJsConstructor {
          @JsConstructor
          SuperPackagePrivateJsConstructor() {}
          public SuperPackagePrivateJsConstructor(int... a) { this(); }
        }
        """,
        "test.BadImplicitJsConstructor",
        """
        import jsinterop.annotations.*;
        import otherpkg.SuperPackagePrivateJsConstructor;
        @JsType
        public class BadImplicitJsConstructor extends SubBuggyJsType {
        > Error: Implicit JsConstructor 'BadImplicitJsConstructor()' can only delegate to super JsConstructor 'SubBuggyJsType(int)'.
          @JsType
          public static class SubPackagePrivateJsConstructor extends SuperPackagePrivateJsConstructor {
          > Error: Implicit JsConstructor 'SubPackagePrivateJsConstructor()' can only delegate to super JsConstructor 'SuperPackagePrivateJsConstructor()'.
          }
        }
        """,
        "test.ImplicitConstructor",
        """
        import jsinterop.annotations.*;
        public class ImplicitConstructor extends BuggyJsType {
        > Error: Class 'ImplicitConstructor' should have a JsConstructor.
        }
        """,
        "test.ImplicitJsConstructor",
        """
        import jsinterop.annotations.*;
        @JsType
        public class ImplicitJsConstructor extends BuggyJsType {
          // Correct: Implicit JsConstructor delegating to the JsConstructor.
        }
        class DelegatingToImplicitConstructor extends ImplicitJsConstructor {
        > Error: Class 'DelegatingToImplicitConstructor' should have a JsConstructor.
          public DelegatingToImplicitConstructor(int a) { }
        }
        """);
  }

  public void testMultipleConstructorsNotAllDelegatedToJsConstructorFails() {
    assertWithInlineMessages(
        "test.Buggy",
        """
        import jsinterop.annotations.*;
        @JsType
        public class Buggy {
        > Error: JsConstructor 'Buggy()' can be a JsConstructor only if all other constructors in the class delegate to it.
          public Buggy() {}
          private Buggy(int a) {
            new Buggy();
          }
        }
        """);
  }

  public void testMultipleJsConstructorsFails() {
    assertWithInlineMessages(
        "test.Buggy",
        """
        import jsinterop.annotations.*;
        @JsType
        public class Buggy {
        > Error: More than one JsConstructor exists for 'Buggy'.
          public Buggy() {}
          public Buggy(int a) {
            this();
          }
        }
        """);
  }

  public void testNonCollidingAccidentalOverrideSucceeds() {
    assertTranspileSucceeds(
            "test.Buggy",
            """
            import jsinterop.annotations.*;
            interface Foo {
              void doIt(Object foo);
            }
            class ParentParent {
              public void doIt(String x) {}
            }
            @JsType
            class Parent extends ParentParent {
              Parent() {}
              public void doIt(Object x) {}
            }
            public class Buggy extends Parent implements Foo {}
            """)
        .assertNoWarnings();
  }

  public void testJsNameInvalidNamesFails() {
    assertWithInlineMessages(
        "test.Buggy",
        """
        import jsinterop.annotations.*;
        @JsType(name = "a.b.c") public class Buggy {
           > Error: 'Buggy' has invalid name 'a.b.c'.
           @JsMethod(name = "34s") public void m() {}
           > Error: 'void Buggy.m()' has invalid name '34s'.
           @JsProperty(name = "s^") public int  m;
           > Error: 'Buggy.m' has invalid name 's^'.
           @JsProperty(name = "") public int n;
           > Error: 'Buggy.n' cannot have an empty name.
           @JsMethod(name = "a.b") static void o() {}
           > Error: 'void Buggy.o()' has invalid name 'a.b'.
           @JsMethod(name = "") static void p() {}
           > Error: 'void Buggy.p()' cannot have an empty name.
           @JsMethod(name = "") void q() {}
           > Error: 'void Buggy.q()' cannot have an empty name.
           @JsMethod(name = "") static native void r();
           > Error: 'void Buggy.r()' cannot have an empty name.
           @JsMethod(namespace = "34s", name = "") static native void s();
           > Error: 'void Buggy.s()' has invalid namespace '34s'.
           @JsProperty(name = "a.c") static int t;
           > Error: 'Buggy.t' has invalid name 'a.c'.
           @JsProperty(name = "") int u;
           > Error: 'Buggy.u' cannot have an empty name.
           @JsProperty(namespace ="a.b.c", name = "") int v;
           > Error: 'Buggy.v' cannot have an empty name.
           @JsProperty(namespace = "34s", name = "") static native int w();
        > Error: 'int Buggy.w()' has invalid namespace '34s'.
        }
        @JsType(namespace = JsPackage.GLOBAL, name = "a.b.d")
        class OtherBuggy { }
        > Error: 'OtherBuggy' has invalid name 'a.b.d'.
        @JsType(isNative = true, namespace = JsPackage.GLOBAL, name = "*")
        class BadGlobalStar { }
        > Error: Only native interfaces in the global namespace can be named '*'.
        @JsType(namespace = JsPackage.GLOBAL, name = "?") interface BadGlobalWildcard { }
        > Error: Only native interfaces in the global namespace can be named '?'.
        @JsType(isNative = true, namespace = "a.b", name = "*") interface BadStar { }
        > Error: Only native interfaces in the global namespace can be named '*'.
        @JsEnum(isNative = true, namespace = "a.b", name = "=") enum NativeEnum { }
        > Error: 'NativeEnum' has invalid name '='.
        @JsEnum(namespace = "a.b", name = "c.d") enum MyJsEnum { }
            > Error: 'MyJsEnum' has invalid name 'c.d'.
        """);
  }

  public void testJsNameEmptyNamesSucceeds() {
    assertTranspileSucceeds(
            "test.Buggy",
            """
            import jsinterop.annotations.*;
            public class Buggy {
               @JsMethod(namespace = "foo.buzz", name = "") static native void buzz();
               @JsProperty(namespace = "foo.bar", name = "") static native String bar();
            }
            """)
        .assertNoWarnings();
  }

  public void testJsNameInvalidNamespacesFails() {
    assertWithInlineMessages(
        "test.Buggy",
        """
        import jsinterop.annotations.*;
        @JsType class Super {
           @JsMethod(name = "custom") public void r() {}
        }
        @JsType(namespace = "a.b.") public class Buggy extends Super {
        > Error: 'Buggy' has invalid namespace 'a.b.'.
           @JsMethod(namespace = "34s") public native static void m();
           > Error: 'void Buggy.m()' has invalid namespace '34s'.
           @JsMethod(namespace = "") public native static void o();
           > Error: 'void Buggy.o()' cannot have an empty namespace.
           @JsProperty(namespace = "") public int p;
           > Error: Instance member 'Buggy.p' cannot declare a namespace.
           @JsMethod(namespace = "a") public void q() {}
           > Error: Instance member 'void Buggy.q()' cannot declare a namespace.
           @JsMethod(namespace = "b") public void r() {}
           > Error: Instance member 'void Buggy.r()' cannot declare a namespace.
        }
        @JsType(isNative = true) class NativeClass {
           @JsProperty(namespace = "s^") public static int  n;
           > Error: 'NativeClass.n' has invalid namespace 's^'.
        }
        @JsType(namespace = "<window>") class JsTypeOnWindow {
           @JsProperty(namespace = "<window>") public static int r;
           > Error: Non-native member 'JsTypeOnWindow.r' cannot declare a namespace.
           @JsMethod(namespace = "<window>") public static  void s() {}
           > Error: Non-native member 'void JsTypeOnWindow.s()' cannot declare a namespace.
        }
        @JsType(namespace = JsPackage.GLOBAL) class InvalidGlobal {
           @JsMethod(namespace = JsPackage.GLOBAL) public static void m() {}
           > Error: Non-native member 'void InvalidGlobal.m()' cannot declare a namespace.
           @JsProperty(namespace = JsPackage.GLOBAL) public static int n;
           > Error: Non-native member 'InvalidGlobal.n' cannot declare a namespace.
        }
        @JsType(namespace = "") class NonNativeClass {}
        > Error: 'NonNativeClass' cannot have an empty namespace.
        @JsEnum(isNative = true, namespace = "=") enum NativeEnum { }
        > Error: 'NativeEnum' has invalid namespace '='.
        @JsEnum(namespace = "^") enum MyJsEnum { }
        > Error: 'MyJsEnum' has invalid namespace '^'.
        """);
  }

  public void testJsNameGlobalNamespacesSucceeds() {
    assertTranspileSucceeds(
            "test.Buggy",
            """
            import jsinterop.annotations.*;
            @JsType(namespace = JsPackage.GLOBAL) public class Buggy {
               @JsMethod(namespace = JsPackage.GLOBAL) public static native void m();
               @JsMethod(namespace = JsPackage.GLOBAL, name = "a.b")
               public static native void o();
            }
            @JsType(isNative = true, namespace = JsPackage.GLOBAL, name = "a.c")
            class NativeOnGlobalNamespace {
               @JsMethod(namespace = JsPackage.GLOBAL, name = "a.d") static native void o();
               @JsMethod(namespace = JsPackage.GLOBAL, name = "a.e") static native void getP();
               @JsProperty(namespace = JsPackage.GLOBAL, name = "a.f") public static int n;
               @JsProperty(namespace = JsPackage.GLOBAL) public static int m;
            }
            @JsType(isNative = true, namespace = "<window>", name = "a.g")
            class NativeOnWindowNamespace {
               @JsMethod(namespace = "<window>", name = "a.h") static native void q();
               @JsMethod(namespace = "<window>", name = "a.i") static native void getR();
               @JsProperty(namespace = "<window>", name = "a.j") public static int s;
            }
            @JsType(isNative = true, namespace = JsPackage.GLOBAL, name = "*")
            interface Star {
            }
            @JsType(isNative = true, namespace = JsPackage.GLOBAL, name = "?")
            interface Wildcard {
            }
            """)
        .assertNoWarnings();
  }

  public void testNativeJsTypeEmptyNamespaceSucceeds() {
    assertTranspileSucceeds(
            "test.Buggy",
            """
            import jsinterop.annotations.*;
            @JsType(isNative = true, namespace = "", name = "a.c")
            class NativeOnTopLevelNamespace {}
            """)
        .assertNoWarnings();
  }

  public void testSingleJsTypeSucceeds() {
    assertTranspileSucceeds(
            "test.Buggy",
            """
            import jsinterop.annotations.*;
            @JsType
            public class Buggy {
              public static void show1() {}
              public void show2() {}
            }
            """)
        .assertNoWarnings();
  }

  public void testNativeJsTypeWithSpecialNativeEnclosingJsTypeFails() {
    assertWithInlineMessages(
        "test.Buggy",
        """
         import jsinterop.annotations.*;
         @JsType(isNative=true, namespace=JsPackage.GLOBAL, name="*") interface Star {
           @JsType(isNative=true) class C {}
           > Error: Native JsType 'C' cannot be nested under namespace '*'.
           @JsType(isNative=true) interface I {}
           > Error: Native JsType 'I' cannot be nested under namespace '*'.
           @JsEnum(isNative=true) enum E { V }
           > Error: Native JsType 'E' cannot be nested under namespace '*'.
         }
         @JsType(isNative=true, namespace=JsPackage.GLOBAL, name="number") class Num {
           @JsType(isNative=true) static class C {}
           > Error: Native JsType 'C' cannot be nested under namespace 'number'.
         }
         @JsType(isNative=true, namespace=JsPackage.GLOBAL, name="gbigint") interface GBInt {
           @JsType(isNative=true) class C {}
           > Error: Native JsType 'C' cannot be nested under namespace 'gbigint'.
         }
         class Buggy {}
        """);
  }

  public void testNativeJsTypeWithNativeEnclosingJsTypeSucceeds() {
    assertTranspileSucceeds(
            "test.Buggy",
            """
             import jsinterop.annotations.*;
             // Outer type has a custom namespace, so it's not a special type in JS
             @JsType(isNative = true, namespace = "my.package", name = "number")
             interface Num {
               @JsType(isNative = true)
               interface A {}
             }
             // Inner type explicitly "unnests" itself into the global namespace
             @JsType(isNative = true, namespace = JsPackage.GLOBAL, name = "*")
             interface Star {
               @JsType(isNative = true, namespace = JsPackage.GLOBAL, name = "inner")
               interface Inner {}
             }
             class Buggy {}
            """)
        .assertNoWarnings();
  }

  public void testJsFunctionSucceeds() {
    assertTranspileSucceeds(
            "test.Buggy",
            """
            import jsinterop.annotations.*;
            @JsFunction
            interface Function {
              int getFoo();
              @JsOverlay
              static String s = new String();
              @JsOverlay
              default void m() {}
              @JsOverlay
              static void n() {}
            }
            public final class Buggy implements Function {
              public int getFoo() { return 0; }
              public final void blah() {}
              public void blat() {}
              private void bleh() {}
              static void blet() {
                new Function() {
                   public int getFoo() { return 0; }
                }.getFoo();
              }
              {}
              static {}
              String x = new String();
              static int y;
            }
            @JsFunction
            interface Function2 {
              Object getFoo();
            }
            final class Buggy2 implements Function2 {
              public String getFoo() { return null;}
            }
            @JsFunction
            interface ParametricFunction<T> {
              Object getFoo(T t);
            }
            final class ImplementationWithBridge implements ParametricFunction<String> {
              public Double getFoo(String s) { return new Double(0); }
            }
            class Main {
              public static void main() {
                Object o;
                o = (ParametricFunction<?>) (s) -> (Double) null;
              }
            }
            """)
        .assertNoWarnings();
  }

  public void testJsFunctionInvalidInterfaceFails() {
    assertWithInlineMessages(
        "test.Buggy",
        """
        import jsinterop.annotations.*;
        @JsFunction
        interface Function {
          int getFoo();
        }
        @JsFunction
        interface InvalidFunction {
          @JsProperty
          int getFoo();
        > Error: JsFunction interface member 'int InvalidFunction.getFoo()' cannot be JsMethod nor JsProperty nor JsConstructor.
          default void m() {}
        > Error: JsFunction interface 'InvalidFunction' cannot declare non-JsOverlay member 'void InvalidFunction.m()'.
          int f = 0;
        > Error: JsFunction interface 'InvalidFunction' cannot declare non-JsOverlay member 'InvalidFunction.f'.
          static void n() {}
        > Error: JsFunction interface 'InvalidFunction' cannot declare non-JsOverlay member 'void InvalidFunction.n()'.
        }
        @JsFunction
        interface JsFunctionExtendsInterface extends Cloneable {
        > Error: JsFunction 'JsFunctionExtendsInterface' cannot extend other interfaces.
          void foo();
        }
        interface InterfaceExtendsJsFunction extends Function {}
        > Error: 'InterfaceExtendsJsFunction' cannot extend JsFunction 'Function'.
        class BaseClass {}
        final class JsFunctionExtendingBaseClass extends BaseClass implements Function {
        > Error: JsFunction implementation 'JsFunctionExtendingBaseClass' cannot extend a class.
          public int getFoo() { return 0; }
        }
        final class JsFunctionMultipleInterfaces implements Cloneable, Function {
        > Error: JsFunction implementation 'JsFunctionMultipleInterfaces' cannot implement more than one interface.
          public int getFoo() { return 0; }
        }
        @JsFunction @JsType
        interface InvalidJsTypeJsFunction {
        > Error: 'InvalidJsTypeJsFunction' cannot be both a JsFunction and a JsType at the same time.
          void n();
        > Error: JsFunction interface member 'void InvalidJsTypeJsFunction.n()' cannot be JsMethod nor JsProperty nor JsConstructor.
        }
        @JsFunction
        class InvalidJsFunctionClass {
        > Error: JsFunction 'InvalidJsFunctionClass' has to be a functional interface.
        }
        interface Foo {
          int getFoo();
        }
        final class JsFunctionImplementingDefaultMethod implements Foo, Function {
        > Error: JsFunction implementation 'JsFunctionImplementingDefaultMethod' cannot implement more than one interface.
          public int getFoo() { return 0; }
        }
        @JsFunction
        interface FunctionWithDefaultMethod {
        > Error: JsFunction 'FunctionWithDefaultMethod' has to be a functional interface.
          default int getFoo() { return 0; }
        }
        @JsFunction
        interface JsFunctionWithMethodDefinedTypeVariable {
          <T> void m();
        > Error: JsFunction 'void JsFunctionWithMethodDefinedTypeVariable.m()' cannot declare type parameters. Type parameters must be declared on the enclosing interface instead.
        }
        """);
  }

  public void testJsFunctionInvalidImplementationFails() {
    assertWithInlineMessages(
        "test.Buggy",
        """
        import jsinterop.annotations.*;
        @JsFunction
        interface Function {
          int getFoo();
        }
        public final class Buggy implements Function {
          @JsConstructor
          Buggy() { }
        > Error: JsFunction implementation member 'Buggy()' cannot be JsMethod nor JsProperty nor JsConstructor.
          @JsProperty
          public int getFoo() { return 0; }
        > Error: JsFunction implementation member 'int Buggy.getFoo()' cannot be JsMethod nor JsProperty nor JsConstructor.
          @JsMethod
          private void bleh() {}
        > Error: JsFunction implementation member 'void Buggy.bleh()' cannot be JsMethod nor JsProperty nor JsConstructor.
          @JsMethod
          private native void nativeMethod();
        > Error: JsFunction implementation method 'void Buggy.nativeMethod()' cannot be native.
          @JsProperty
          public int prop = 0;
        > Error: JsFunction implementation member 'Buggy.prop' cannot be JsMethod nor JsProperty nor JsConstructor.
          public String toString() { return ""; }
        > Error: JsFunction implementation method 'String Buggy.toString()' cannot override a supertype method.
          public boolean equals(Object o) { return false; }
        > Error: JsFunction implementation method 'boolean Buggy.equals(Object)' cannot override a supertype method.
          public int hashCode() { return 0; }
        > Error: JsFunction implementation method 'int Buggy.hashCode()' cannot override a supertype method.
        }
        class NonFinalJsFunction implements Function {
        > Error: JsFunction implementation 'NonFinalJsFunction' must be final.
          public int getFoo() { return 0; }
        }
        @JsType
        final class JsFunctionMarkedAsJsType implements Function {
        > Error: 'JsFunctionMarkedAsJsType' cannot be both a JsFunction implementation and a JsType at the same time.
          public int getFoo() { return 0; }
        > Error: JsFunction implementation member 'int JsFunctionMarkedAsJsType.getFoo()' cannot be JsMethod nor JsProperty nor JsConstructor.
        }
        abstract class AbstractFunctionImplementation implements Function {
        > Error: JsFunction implementation 'AbstractFunctionImplementation' must be final.
        }
        interface Foo {
          int getFoo();
        }
        class Main {
          public static void main() {
            Object o = (Foo & Function) () -> 0;
        > Error: JsFunction lambda can only implement the JsFunction interface.
          }
        }
        """);
  }

  public void testJsFunctionRecursiveFails() {
    assertWithInlineMessages(
        "test.Buggy",
        """
        import jsinterop.annotations.*;
        import java.util.List;
        @JsFunction
        interface MutuallyRecursiveFunctionA {
          void m(MutuallyRecursiveFunctionB f);
        > Error: JsFunction 'void MutuallyRecursiveFunctionA.m(MutuallyRecursiveFunctionB f)' cannot refer recursively to itself (via MutuallyRecursiveFunctionA MutuallyRecursiveFunctionB.m()). (b/153591461)
        }
        @JsFunction
        interface MutuallyRecursiveFunctionB {
          MutuallyRecursiveFunctionA m();
        > Error: JsFunction 'MutuallyRecursiveFunctionA MutuallyRecursiveFunctionB.m()' cannot refer recursively to itself (via void MutuallyRecursiveFunctionA.m(MutuallyRecursiveFunctionB)). (b/153591461)
        }
        @JsFunction
        interface WithoutError {
          void m(IndirectReference f);
        }
        @JsFunction
        interface IndirectReference {
          void m(List<List<IndirectReference>> f);
        > Error: JsFunction 'void IndirectReference.m(List<List<IndirectReference>> f)' cannot refer recursively to itself. (b/153591461)
        }
        @JsFunction
        interface JsFunctionNotInvolvedInCycle<T> {
          void m(T t);
        }
        @JsFunction
        interface IndirectReferenceThroughJsFunction {
          void m(JsFunctionNotInvolvedInCycle<IndirectReferenceThroughJsFunction> f);
        > Error: JsFunction 'void IndirectReferenceThroughJsFunction.m(JsFunctionNotInvolvedInCycle<IndirectReferenceThroughJsFunction> f)' cannot refer recursively to itself. (b/153591461)
        }
        @JsFunction
        interface ArrayReference {
          void m(IndirectReference[] f);
        }
        @JsFunction
        interface TypeVariableReference<T extends TypeVariableReference<T>> {
          void m(T f);
        > Error: JsFunction 'void TypeVariableReference.m(T f)' cannot refer recursively to itself. (b/153591461)
        }
        @JsFunction
        interface TypeVariableWithIntersectionBound<T extends List<T> & TypeVariableWithIntersectionBound<T>> {
          void m(T f);
        > Error: JsFunction 'void TypeVariableWithIntersectionBound.m(T f)' cannot refer recursively to itself. (b/153591461)
        }
        """);
  }

  public void testJsFunctionImplementationInstanceofFails() {
    assertWithInlineMessages(
        "test.Buggy",
        """
        import jsinterop.annotations.*;
        @JsFunction
        interface Function {
          int getFoo();
        }
        final class Buggy implements Function {
          public int getFoo() { return 0; }
        }
        class Main {
          public static void main() {
            if (new Object() instanceof Buggy) {}
        > Error: Cannot do instanceof against JsFunction implementation 'Buggy'.
          }
        }
        """);
  }

  public void testNativeJsTypeStaticInitializerSucceeds() {
    assertTranspileSucceeds(
            "test.Buggy",
            """
            import jsinterop.annotations.*;
            @JsType(isNative = true)
            public class Buggy {
              static {
                int x = 1;
              }
            }
            @JsType(isNative = true)
            class Buggy2 {
              static {
                Object.class.getName();
              }
            }
            """)
        .assertNoWarnings();
  }

  public void testNativeJsTypeInstanceInitializerFails() {
    assertWithInlineMessages(
        "test.Buggy",
        """
        import jsinterop.annotations.*;
        @JsType(isNative = true)
        public class Buggy {
        > Error: Native JsType 'Buggy' cannot have an instance initializer.
          {
            Object.class.getName();
          }
        }
        """);
  }

  public void testNativeJsTypeNonEmptyConstructorFails() {
    assertWithInlineMessages(
        "test.Buggy",
        """
        import jsinterop.annotations.*;
        @JsType(isNative = true)
        public class Buggy {
          public Buggy(int n) {
        > Error: Native JsType constructor 'Buggy(int n)' cannot have non-empty method body.
            n++;
          }
        }
        """);
  }

  public void testNativeJsTypeImplicitSuperSucceeds() {
    newTesterWithDefaults()
        .addCompilationUnit(
            "test.Buggy",
            """
            import jsinterop.annotations.*;
            @JsType(isNative = true)
            public class Buggy extends Super {
              public Buggy(int n) {}
            }
            """)
        .addCompilationUnit(
            "test.Super",
            """
            import jsinterop.annotations.*;
            @JsType(isNative = true)
            public class Super {
              public Super() {}
            }
            """)
        .assertTranspileSucceeds()
        .assertNoWarnings();
  }

  public void testNativeJsTypeExplicitSuperSucceeds() {
    newTesterWithDefaults()
        .addCompilationUnit(
            "test.Buggy",
            """
            import jsinterop.annotations.*;
            @JsType(isNative = true)
            public class Buggy extends Super {
              public Buggy(int n) {
                super(n);
              }
            }
            """)
        .addCompilationUnit(
            "test.Super",
            """
            import jsinterop.annotations.*;
            @JsType(isNative = true)
            public class Super {
              public Super(int x) {}
            }
            """)
        .assertTranspileSucceeds()
        .assertNoWarnings();
  }

  public void testNativeJsTypeExplicitSuperWithEffectSucceeds() {
    newTesterWithDefaults()
        .addCompilationUnit(
            "test.Buggy",
            """
            import jsinterop.annotations.*;
            @JsType(isNative = true)
            public class Buggy extends Super {
              public Buggy(int n) {
                super(n++);
              }
            }
            """)
        .addCompilationUnit(
            "test.Super",
            """
            import jsinterop.annotations.*;
            @JsType(isNative = true)
            public class Super {
              public Super(int x) {}
            }
            """)
        .assertTranspileSucceeds()
        .assertNoWarnings();
  }

  public void testJsTypeInterfaceInInstanceofFails() {
    assertWithInlineMessages(
        "test.Buggy",
        """
        import jsinterop.annotations.*;
        @JsType(isNative=true) interface IBuggy {}
        public class Buggy {
          public Buggy() { if (new Object() instanceof IBuggy) {} }
        > Error: Cannot do instanceof against native JsType interface 'IBuggy'.
        }
        """);
  }

  public void testJsTypeInterfaceInPatternFails() {
    assertWithInlineMessages(
        "test.Buggy",
        """
        import jsinterop.annotations.*;
        @JsType(isNative=true) interface IBuggy {}
        record R(IBuggy b) {}
        public class Buggy {
          public Buggy() {
            switch (new Object()) {
             case IBuggy b -> {}
        > Error: Cannot pattern match against native JsType interface 'IBuggy'.
             case R(IBuggy b) -> {}
        > Error: Cannot pattern match against native JsType interface 'IBuggy'.
             default -> {}
            }
          }
        }
        """);
  }

  public void testNativeJsTypeEnumFails() {
    assertWithInlineMessages(
        "test.Buggy",
        """
        import jsinterop.annotations.*;
        @JsType(isNative = true)
        public enum Buggy {
        > Error: Enum 'Buggy' cannot be a native JsType. Use '@JsEnum(isNative = true)' instead.
          A,
          B
        }
        """);
  }

  public void testJsEnumIllegalDeclarationsFails() {
    assertWithInlineMessages(
        "test.MyJsEnum",
        """
        import jsinterop.annotations.*;
        @JsEnum @JsType
        enum MyJsTypeJsEnum { }
        > Error: 'MyJsTypeJsEnum' cannot be both a JsEnum and a JsType at the same time.
        @JsEnum
        interface InterfaceWithJsEnum { }
        > Error: JsEnum 'InterfaceWithJsEnum' has to be an enum type.
        interface MyInterface { }
        @JsEnum
        enum JsEnumImplementingInterface implements MyInterface { }
        > Error: JsEnum 'JsEnumImplementingInterface' cannot implement any interface.
        class EnclosingClass {
          void main() {
            @JsEnum
            enum LocalJsEnum { }
        > Error: Local enum 'LocalJsEnum' cannot be a JsEnum.
          }
        }
        """);
  }

  public void testJsEnumConstructorsAndFieldsFails() {
    assertWithInlineMessages(
        "test.MyJsEnum",
        """
        import jsinterop.annotations.*;
        @JsEnum
        public enum MyJsEnum {
        > Error: Non-custom-valued JsEnum 'MyJsEnum' cannot have a field named 'value'.
          A;
          MyJsEnum() { }
        > Error: Non-custom-valued JsEnum 'MyJsEnum' cannot have constructor 'MyJsEnum()'.
          MyJsEnum(int x) { }
        > Error: Non-custom-valued JsEnum 'MyJsEnum' cannot have constructor 'MyJsEnum(int x)'.
          {}
        > Error: JsEnum 'MyJsEnum' cannot have an instance initializer.
          int instanceField;
        > Error: JsEnum 'MyJsEnum' cannot have instance field 'MyJsEnum.instanceField'.
          int value = 5;
        }
        """);
  }

  public void testJsEnumInvalidMembersFails() {
    assertWithInlineMessages(
        "test.JsEnumWithInvalidMembers",
        """
        import jsinterop.annotations.*;
        @JsEnum
        enum JsEnumWithInvalidMembers {
          A;
          @JsMethod static void m() {}
        > Error: JsEnum member 'void JsEnumWithInvalidMembers.m()' cannot be JsMethod nor JsProperty nor JsConstructor.
          @JsProperty static int getP() { return 1;}
        > Error: JsEnum member 'int JsEnumWithInvalidMembers.getP()' cannot be JsMethod nor JsProperty nor JsConstructor.
          @JsMethod static native void n();
        > Error: JsEnum method 'void JsEnumWithInvalidMembers.n()' cannot be native.
          @JsMethod native void o();
        > Error: JsEnum method 'void JsEnumWithInvalidMembers.o()' cannot be native.
          public String toString() { return null; }
        > Error: JsEnum method 'String JsEnumWithInvalidMembers.toString()' cannot override a supertype method.
        }
        """);
  }

  public void testJsEnumUnsupportedMethodsFails() {
    assertWithInlineMessages(
        "test.MyJsEnum",
        """
        import java.util.function.*;
        import jsinterop.annotations.*;
        @JsEnum
        public enum MyJsEnum {
          A;
          static void main() {
            Supplier<String> s = A::name;
        > Error: JsEnum 'MyJsEnum' does not support 'String Enum.name()'.
            MyJsEnum.values();
        > Error: JsEnum 'MyJsEnum' does not support 'MyJsEnum[] MyJsEnum.values()'. (b/118228329)
            MyJsEnum.valueOf(null);
        > Error: JsEnum 'MyJsEnum' does not support 'MyJsEnum MyJsEnum.valueOf(String)'.
          }
        }
        """);
  }

  public void testJsEnumOverlayAndSuperFails() {
    assertWithInlineMessages(
        "test.MyJsEnum",
        """
        import java.util.function.*;
        import jsinterop.annotations.*;
        @JsEnum
        public enum MyJsEnum {
          A;
          @JsOverlay
          public final void anOverlayMethod() {
        > Error: JsOverlay 'void MyJsEnum.anOverlayMethod()' can only be declared in a native type or @JsFunction interface.
            super.ordinal();
          }
          public final void aMethod() {
            super.name();
        > Error: Cannot use 'super' in JsEnum method 'void MyJsEnum.aMethod()'.
        > Error: JsEnum 'MyJsEnum' does not support 'String Enum.name()'.
            Supplier<String> l = () -> super.toString();
        > Error: Cannot use 'super' in JsEnum method 'void MyJsEnum.aMethod()'.
            Supplier<String> s = super::toString;
        > Error: Cannot use 'super' in JsEnum method 'void MyJsEnum.aMethod()'.
            class LocalClass {
              void localMethod() {
                MyJsEnum.super.toString();
        > Error: Cannot use 'super' in JsEnum method 'void MyJsEnum.aMethod()'.
              }
            }
          }
        }
        """);
  }

  public void testJsEnumBoundsAndSpecializationFails() {
    assertWithInlineMessages(
        "test.MyJsEnum",
        """
        import jsinterop.annotations.*;
        @JsEnum enum MyJsEnum { A }
        @JsEnum(hasCustomValue = true) enum CustomValued {
          A(1);
          int value;
          CustomValued(int value) { this.value = value; }
        }
        class AListSubclass<T extends MyJsEnum> {
        > Error: Type 'AListSubclass' cannot define a type variable with a JsEnum as a bound.
          class Inner {} // Should not re-report enclosing type parameter.
        }
        abstract class WithFunctionReturningEnum {
          abstract Enum f();
        }
        abstract class SpecializingEnumToJsEnum extends WithFunctionReturningEnum {
          abstract MyJsEnum f();
        > Error: Method 'MyJsEnum SpecializingEnumToJsEnum.f()' cannot override method 'Enum WithFunctionReturningEnum.f()' with a JsEnum return type.
        }
        abstract class WithFunctionReturningComparable {
          abstract Comparable f();
        }
        abstract class SpecializingComparableToCustomValuedJsEnum
            extends WithFunctionReturningComparable {
          abstract CustomValued f();
        > Error: Method 'CustomValued SpecializingComparableToCustomValuedJsEnum.f()' cannot override method 'Comparable WithFunctionReturningComparable.f()' with a JsEnum return type.
        }
        interface Supplier<T> {
          T get();
        }
        class SpecializingSupplierToJsEnum implements Supplier<Enum<?>> {
          public MyJsEnum get() { return MyJsEnum.A; }
        > Error: Method 'MyJsEnum SpecializingSupplierToJsEnum.get()' cannot override method 'T Supplier.get()' with a JsEnum return type.
        }
        class SpecializingSupplierToCustomValuedJsEnum implements Supplier<Comparable<?>> {
          public CustomValued get() { return CustomValued.A; }
        > Error: Method 'CustomValued SpecializingSupplierToCustomValuedJsEnum.get()' cannot override method 'T Supplier.get()' with a JsEnum return type.
        }
        interface EnumGetter {
          Enum<?> get();
        }
        class BaseReturningJsEnum {
          public MyJsEnum get() { return MyJsEnum.A; }
        }
        class AccidentalSpecializingEnumToJsEnum
        > Error: Method 'MyJsEnum BaseReturningJsEnum.get()' cannot override method 'Enum<?> EnumGetter.get()' with a JsEnum return type.
            extends BaseReturningJsEnum implements EnumGetter {}
        class GenericBase<T> {
          public T get() { return null; }
        }
        class AccidentalSpecializingSupplierToJsEnum
        > Error: Method 'MyJsEnum GenericBase.get()' cannot override method 'T Supplier.get()' with a JsEnum return type.
            extends GenericBase<MyJsEnum> implements Supplier<Enum<?>> {}
        interface JsEnumGetter {
          MyJsEnum get();
        }
        interface CombinedEnumGetter extends EnumGetter, JsEnumGetter {}
        > Error: Method 'MyJsEnum JsEnumGetter.get()' cannot override method 'Enum<?> EnumGetter.get()' with a JsEnum return type.
        interface CombinedEnumGetterReversed extends JsEnumGetter, EnumGetter {}
        > Error: Method 'MyJsEnum JsEnumGetter.get()' cannot override method 'Enum<?> EnumGetter.get()' with a JsEnum return type.
        interface EnumListGetter {
          java.util.List<? extends Enum<?>> get();
        }
        interface JsEnumListGetter {
          java.util.List<MyJsEnum> get();
        }
        interface CombinedEnumListGetter extends EnumListGetter, JsEnumListGetter {}
        > Error: Method 'List<MyJsEnum> JsEnumListGetter.get()' cannot override method 'List<?> EnumListGetter.get()' with a JsEnum return type.
        """);
  }

  public void testJsEnumIntersectionLambdaFails() {
    assertWithInlineMessages(
        "test.Main",
        """
        import java.io.Serializable;
        import java.util.List;
        import java.util.function.Consumer;
        import java.util.function.Supplier;
        import jsinterop.annotations.*;
        public class Main {
          @JsEnum
          enum MyJsEnum {
            A;
            static MyJsEnum getA() { return A; }
          }
          @JsEnum(isNative = true)
          enum NativeEnum {
            A
          }
          interface ObjectGetter { Object get(); }
          interface EnumGetter { Enum<?> get(); }
          interface JsEnumGetter { MyJsEnum get(); }
          interface NativeEnumGetter { NativeEnum get(); }
          interface SubJsEnumConsumer extends Consumer<MyJsEnum> {
            @Override
            void accept(MyJsEnum e);
          }
          interface ListGetter { List<? extends Enum<?>> get(); }
          interface JsEnumListGetter { List<MyJsEnum> get(); }
          interface ObjectArrayGetter { Object[] get(); }
          interface JsEnumArrayGetter { MyJsEnum[] get(); }
          static void test(List<MyJsEnum> jsEnumList) {
            Object o1 = (ObjectGetter & JsEnumGetter) () -> MyJsEnum.A;
        > Error: JsEnum lambda cannot have an intersection type.
            Object o2 = (JsEnumGetter & ObjectGetter) () -> MyJsEnum.A;
        > Error: JsEnum lambda cannot have an intersection type.
            Object o3 = (ObjectGetter & Supplier<MyJsEnum>) () -> MyJsEnum.A;
        > Error: JsEnum lambda cannot have an intersection type.
            Object o4 = (ObjectGetter & JsEnumGetter) MyJsEnum::getA;
        > Error: JsEnum lambda cannot have an intersection type.
            Object o5 = (EnumGetter & JsEnumGetter) () -> null;
        > Error: JsEnum lambda cannot have an intersection type.
            Object o6 = (JsEnumGetter & Serializable) () -> MyJsEnum.A;
        > Error: JsEnum lambda cannot have an intersection type.
            Object o7 = (SubJsEnumConsumer & Consumer<MyJsEnum>) x -> {};
        > Error: JsEnum lambda cannot have an intersection type.
            Object o8 = (ObjectGetter & NativeEnumGetter) () -> NativeEnum.A;
        > Error: JsEnum lambda cannot have an intersection type.
            Object o9 = (JsEnumListGetter & ListGetter) () -> null;
        > Error: Method 'List<MyJsEnum> JsEnumListGetter.get()' cannot override method 'List<?> ListGetter.get()' with a JsEnum return type.
            Object o10 = (ListGetter & JsEnumListGetter) () -> jsEnumList;
        > Error: 'List<MyJsEnum>' cannot be assigned to 'List<?>'.
            Object o11 = (ObjectArrayGetter & JsEnumArrayGetter) () -> null;
        > Error: JsEnum lambda cannot have an intersection type.
            Object o12 = (JsEnumArrayGetter & Serializable) () -> new MyJsEnum[0];
        > Error: JsEnum lambda cannot have an intersection type.
          }
        }
        """);
  }

  public void testJsEnumConstantBodyFails() {
    assertWithInlineMessages(
        "test.MyJsEnum",
        """
        import jsinterop.annotations.*;
        @JsEnum
        public enum MyJsEnum {
          A {};
        > Error: JsEnum constant 'MyJsEnum.A' cannot have a class body.
        }
        """);
  }

  public void testJsEnumSucceeds() {
    assertTranspileSucceeds(
            "test.MyJsEnum",
            """
            import jsinterop.annotations.*;
            import java.io.Serializable;
            import java.util.Comparator;
            import java.util.function.*;
            @JsEnum
            public enum MyJsEnum {
              A,
              B;
              static void main() {
                A.ordinal();
                A.compareTo(B);
                if (((MyJsEnum) A) instanceof MyJsEnum) {}
                Object o = MyJsEnum.class;
                Consumer<MyJsEnum> consumer = c -> c.ordinal();
                Consumer<? super MyJsEnum> consumer2 = c -> c.ordinal();
                Supplier<? extends MyJsEnum> supplier = () -> MyJsEnum.A;
                ValidCombinedGetter combinedGetter = () -> MyJsEnum.A;
                Object nonJsEnumIntersection = (ObjectGetter & StringGetter) () -> "ok";
                Object serializableStringComparator =
                    (Comparator<String> & Serializable) (a, b) -> a.compareTo(b);
                Object defaultedSuperJsEnumIntersection =
                    (ObjectGetter & SubStringGetterWithDefaultJsEnum) () -> "ok";
              }
              static int field = 5;
              static { }
              public static int aStaticField;
              public void anInstanceMethod() {
                class LocalClass {
                  void localMethod() {
                    // Refers to the super class of LocalClass, not MyJsEnum.
                    super.toString();
                  }
                }
              }
              public static void aStaticMethod() { }
            }
            interface ObjectGetter { Object get(); }
            interface StringGetter { String get(); }
            interface SuperWithJsEnumDefaulted {
              void unused(MyJsEnum e);
              String get();
            }
            interface SubStringGetterWithDefaultJsEnum extends SuperWithJsEnumDefaulted {
              @Override
              default void unused(MyJsEnum e) {}
            }
            interface JsEnumGetter { MyJsEnum get(); }
            interface ValidCombinedGetter extends ObjectGetter, JsEnumGetter {}
            interface List<T> { Object getObject(); }
            class AList<T> { }
            class AListSubclass extends AList<MyJsEnum> implements List<MyJsEnum> {
                public MyJsEnum getObject() { return null; }
            }
            class MyJsEnumSupplier implements Supplier<MyJsEnum> {
              public MyJsEnum get() { return MyJsEnum.A; }
            }
            class MyJsEnumComparableSupplier implements Supplier<Comparable<?>> {
              public MyJsEnum get() { return MyJsEnum.A; }
            }
            class BaseSupplier<T> {
              public T get() { return null; }
            }
            class AccidentalMyJsEnumSupplier
                extends BaseSupplier<MyJsEnum> implements Supplier<MyJsEnum> {}
            """)
        .assertNoWarnings();
  }

  public void testCustomValuedJsEnumConstructorsFails() {
    assertWithInlineMessages(
        "test.CustomValued",
        """
        import jsinterop.annotations.*;
        @JsEnum(hasCustomValue = true)
        public enum CustomValued {
          A(1);
          int value;
          CustomValued(int value) { this.value = value + 2; }
        > Error: Custom-valued JsEnum constructor 'CustomValued(int value)' should have one parameter of the value type and its body should only be the assignment to the value field.
        }
        @JsEnum(hasCustomValue = true)
        enum CustomValuedWithInvalidConstructor {
          A(1);
          int value;
          CustomValuedWithInvalidConstructor(int value) { /* Error: body should be assignment */ }
        > Error: Custom-valued JsEnum constructor 'CustomValuedWithInvalidConstructor(int value)' should have one parameter of the value type and its body should only be the assignment to the value field.
        }
        @JsEnum(hasCustomValue = true)
        enum CustomValuedWithExtraConstructor {
          A(1);
          int value;
          CustomValuedWithExtraConstructor(int value) { this.value = value; }
          CustomValuedWithExtraConstructor(boolean value) { /* Error: only one constructor allowed */ }
        > Error: Custom-valued JsEnum constructor 'CustomValuedWithExtraConstructor(boolean value)' should have one parameter of the value type and its body should only be the assignment to the value field.
        }
        @JsEnum(hasCustomValue = true)
        enum CustomValueMissingConstructor {
        > Error: Custom-valued JsEnum 'CustomValueMissingConstructor' should have a constructor.
          A;
          int value;
        }
        """);
  }

  public void testCustomValuedJsEnumValueFieldFails() {
    assertWithInlineMessages(
        "test.CustomValued",
        """
        import jsinterop.annotations.*;
        @JsEnum(hasCustomValue = true)
        public enum CustomValued {
          A(1);
          int value;
          CustomValued(int value) { this.value = value; }
          static void setValue() {
            A.value = 3;
        > Error: Custom-valued JsEnum value field 'CustomValued.value' cannot be assigned.
          }
        }
        @JsEnum(hasCustomValue = true)
        enum InvalidCustomValueType {
          A(1L);
          long value;
        > Error: Custom-valued JsEnum value field 'InvalidCustomValueType.value' cannot have the type 'long'. The only valid value types are 'int' and 'java.lang.String'. (b/295240966)
          InvalidCustomValueType(long value) { this.value = value; }
        }
        @JsEnum(hasCustomValue = true)
        enum InvalidCustomValueType2 {
          A(false);
          boolean value;
        > Error: Custom-valued JsEnum value field 'InvalidCustomValueType2.value' cannot have the type 'boolean'. The only valid value types are 'int' and 'java.lang.String'. (b/295240966)
          InvalidCustomValueType2(boolean value) { this.value = value; }
        }
        @JsEnum(hasCustomValue = true)
        enum InvalidCustomValueInitializer {
          A(1);
          int value = 5;
        > Error: Custom-valued JsEnum value field 'InvalidCustomValueInitializer.value' cannot have initializer.
          InvalidCustomValueInitializer(int value) { this.value = value; }
        }
        @JsEnum(hasCustomValue = true)
        enum CustomValueStaticField {
        > Error: Custom-valued JsEnum 'CustomValueStaticField' should have a constructor.
          A;
          static int value;
        > Error: Custom-valued JsEnum value field 'CustomValueStaticField.value' cannot be static nor JsOverlay nor JsMethod nor JsProperty.
        }
        """);
  }

  public void testCustomValuedJsEnumConstantsFails() {
    assertWithInlineMessages(
        "test.CustomValued",
        """
        import jsinterop.annotations.*;
        @JsEnum(hasCustomValue = true)
        public enum CustomValued {
          A("  ".length());
        > Error: Custom-valued JsEnum constant 'CustomValued.A' cannot have a non-literal value.
          int value;
          CustomValued(int value) { this.value = value; }
        }
        @JsEnum(hasCustomValue = true)
        enum CustomValueWithIntegerMinValue {
          A(Integer.MIN_VALUE),
        > Error: Custom-valued JsEnum constant 'CustomValueWithIntegerMinValue.A' cannot be equal to Integer.MIN_VALUE.
          B(-2147483648),
        > Error: Custom-valued JsEnum constant 'CustomValueWithIntegerMinValue.B' cannot be equal to Integer.MIN_VALUE.
          C(Integer.MIN_VALUE + 1 - 1);
        > Error: Custom-valued JsEnum constant 'CustomValueWithIntegerMinValue.C' cannot be equal to Integer.MIN_VALUE.
          int value;
          CustomValueWithIntegerMinValue(int value) { this.value = value; }
        }
        @JsEnum(hasCustomValue = true)
        enum CustomValueWithNull {
          A(null),
        > Error: Custom-valued JsEnum constant 'CustomValueWithNull.A' cannot have a null value.
          B((String) null);
        > Error: Custom-valued JsEnum constant 'CustomValueWithNull.B' cannot have a null value.
          String value;
          CustomValueWithNull(String value) { this.value = value; }
        }
        """);
  }

  public void testCustomValuedJsEnumInvalidMembersFails() {
    assertWithInlineMessages(
        "test.CustomValued",
        """
        import jsinterop.annotations.*;
        @JsEnum(hasCustomValue = true)
        public enum CustomValued {
          A(1);
          @JsProperty int value;
        > Error: Custom-valued JsEnum value field 'CustomValued.value' cannot be static nor JsOverlay nor JsMethod nor JsProperty.
          @JsConstructor CustomValued(int value) { this.value = value; }
        > Error: JsEnum member 'CustomValued(int value)' cannot be JsMethod nor JsProperty nor JsConstructor.
          @JsMethod static void m() {}
        > Error: JsEnum member 'void CustomValued.m()' cannot be JsMethod nor JsProperty nor JsConstructor.
        }
        """);
  }

  public void testCustomValuedJsEnumUnsupportedMethodsFails() {
    assertWithInlineMessages(
        "test.CustomValued",
        """
        import jsinterop.annotations.*;
        @JsEnum(hasCustomValue = true)
        public enum CustomValued {
          A(1),
          B(2);
          int value;
          CustomValued(int value) { this.value = value; }
          static void main() {
            A.name();
        > Error: JsEnum 'CustomValued' does not support 'String Enum.name()'.
            B.ordinal();
        > Error: Custom-valued JsEnum 'CustomValued' does not support 'int Enum.ordinal()'.
            A.compareTo(B);
        > Error: Custom-valued JsEnum 'CustomValued' does not support 'int Enum.compareTo(CustomValued)'.
            CustomValued.values();
        > Error: JsEnum 'CustomValued' does not support 'CustomValued[] CustomValued.values()'. (b/118228329)
            CustomValued.valueOf(null);
        > Error: JsEnum 'CustomValued' does not support 'CustomValued CustomValued.valueOf(String)'.
          }
        }
        """);
  }

  public void testCustomValuedJsEnumSucceeds() {
    assertTranspileSucceeds(
            "test.CustomValued",
            """
            import jsinterop.annotations.*;
            @JsEnum(hasCustomValue = true)
            public enum CustomValued {
              A(1),
              B(-1),
              C(0),
              D(1 + 1);
              final int value;
              CustomValued(int value) { this.value = value;}
            }
            """)
        .assertNoWarnings();
  }

  public void testNativeJsEnumUnsupportedMethodsFails() {
    assertWithInlineMessages(
        "test.Native",
        """
        import jsinterop.annotations.*;
        @JsEnum(isNative = true)
        public enum Native {
          A,
          B;
          @JsOverlay
          static void main() {
            A.name();
        > Error: JsEnum 'Native' does not support 'String Enum.name()'.
            B.ordinal();
        > Error: Native JsEnum 'Native' does not support 'int Enum.ordinal()'.
            Native.values();
        > Error: JsEnum 'Native' does not support 'Native[] Native.values()'. (b/118228329)
            Native.valueOf(null);
        > Error: JsEnum 'Native' does not support 'Native Native.valueOf(String)'.
          }
        }
        """);
  }

  public void testNativeJsEnumInvalidMembersFails() {
    assertWithInlineMessages(
        "test.Native",
        """
        import jsinterop.annotations.*;
        @JsEnum(isNative = true)
        public enum Native {
          A;
          static void main() { }
        > Error: Native JsEnum 'Native' cannot declare non-JsOverlay member 'void Native.main()'.
          static int staticField = 1;
        > Error: Native JsEnum 'Native' cannot declare non-JsOverlay member 'Native.staticField'.
          int instanceField;
        > Error: JsEnum 'Native' cannot have instance field 'Native.instanceField'.
        }
        """);
  }

  public void testNativeJsEnumIllegalDeclarationsFails() {
    assertWithInlineMessages(
        "test.Native",
        """
        import jsinterop.annotations.*;
        @JsType(isNative = true)
        interface NativeInterface { }
        @JsEnum(isNative = true)
        enum NativeJsEnumImplementingNativeInterface implements NativeInterface { }
        > Error: JsEnum 'NativeJsEnumImplementingNativeInterface' cannot implement any interface.
        @JsEnum(isNative = true, hasCustomValue = true)
        enum NativeJsEnumDeclaringCustomValueButNoField { }
        > Error: Custom-valued JsEnum 'NativeJsEnumDeclaringCustomValueButNoField' does not have a field named 'value'.
        @JsEnum(isNative = true)
        enum NativeJsEnumNotDeclaringCustomValueButWithValueField {
        > Error: Non-custom-valued JsEnum 'NativeJsEnumNotDeclaringCustomValueButWithValueField' cannot have a field named 'value'.
          A,
          B;
          int value = 1;
        }
        """);
  }

  public void testNativeJsEnumInstanceofAndLiteralFails() {
    assertWithInlineMessages(
        "test.Native",
        """
        import jsinterop.annotations.*;
        @JsEnum(isNative = true)
        public enum Native {
          A;
          @JsOverlay
          static void main() {
            if (A instanceof Native) { }
        > Error: Cannot do instanceof against native JsEnum 'Native'.
            Object o = Native.class;
        > Error: Cannot use native JsEnum literal 'Native.class'.
          }
        }
        """);
  }

  public void testNativeJsEnumSucceeds() {
    assertTranspileSucceeds(
            "test.Native",
            """
            import jsinterop.annotations.*;
            @JsEnum(isNative = true)
            public enum Native {
              A,
              B;
              @JsOverlay
              public void anOverlayMethod() {
                A.compareTo(B);
              }
            }
            @JsEnum(isNative = true, hasCustomValue = true)
            enum NativeJsEnumWithCustomValue {
              A,
              B;
              int value;
            }
            interface List<T> { Object getObject(); }
            class AList<Native> { }
            class AListSubclass<T extends Native>
                extends AList<Native> implements List<Native>  {
                public Native getObject() { return null; }
            }
            interface Consumer<T> {
              void accept(T t);
              static void test() {
                Consumer<Native> consumer = c -> c.toString();
              }
            }
            """)
        .assertNoWarnings();
  }

  public void testJsEnumAssignmentExpressionFails() {
    assertWithInlineMessages(
        "test.Main",
        """
        import jsinterop.annotations.*;
        public class Main {
          @JsEnum(isNative = true) enum Native {A, B}
          @JsEnum enum MyJsEnum {A, B}
          @JsEnum(hasCustomValue = true) enum JsEnumWithCustomValue {
            A(1),
            B(2);
            int value;
            JsEnumWithCustomValue(int value) { this.value = value; }
          }
          private static void main() {
            Enum e = Native.A;
        > Error: JsEnum 'Native' cannot be assigned to 'Enum'.
            e = MyJsEnum.A;
        > Error: JsEnum 'MyJsEnum' cannot be assigned to 'Enum'.
            e = JsEnumWithCustomValue.A;
        > Error: JsEnum 'JsEnumWithCustomValue' cannot be assigned to 'Enum'.
            Comparable c = JsEnumWithCustomValue.A;
        > Error: Custom-valued JsEnum 'JsEnumWithCustomValue' cannot be assigned to 'Comparable'.
            Object o = (Enum) MyJsEnum.A;
        > Error: JsEnum 'MyJsEnum' cannot be cast to 'Enum'.
            o = (Enum<?>) Native.A;
        > Error: JsEnum 'Native' cannot be cast to 'Enum<?>'.
            o = (Comparable<?>) JsEnumWithCustomValue.A;
        > Error: Custom-valued JsEnum 'JsEnumWithCustomValue' cannot be cast to 'Comparable<?>'.
          }
        }
        """);
  }

  public void testJsEnumInstanceofPatternFails() {
    assertWithInlineMessages(
        "test.Main",
        """
        import jsinterop.annotations.*;
        public class Main {
          @JsEnum enum MyJsEnum {A, B}
          @JsEnum(hasCustomValue = true) enum JsEnumWithCustomValue {
            A(1),
            B(2);
            int value;
            JsEnumWithCustomValue(int value) { this.value = value; }
          }
          record Box(MyJsEnum e) {}
          record CustomBox(JsEnumWithCustomValue e) {}
          record Pair(Object first, Box second) {}
          record GenericBox<T>(T value) {}
          private static void main(
              MyJsEnum m, JsEnumWithCustomValue c, Box b, GenericBox<MyJsEnum> g, Object o) {
            if (m instanceof Enum<?> e) {}
        > Error: JsEnum 'MyJsEnum' cannot be pattern matched against 'Enum<?>'.
            if (c instanceof Comparable<?> comparable) {}
        > Error: Custom-valued JsEnum 'JsEnumWithCustomValue' cannot be pattern matched against 'Comparable<?>'.
            if (b instanceof Box(Enum<?> e)) {}
        > Error: JsEnum 'MyJsEnum' cannot be pattern matched against 'Enum<?>'.
            if (g instanceof GenericBox<MyJsEnum>(Enum<?> e)) {}
        > Error: JsEnum 'MyJsEnum' cannot be pattern matched against 'Enum<?>'.
            if (g instanceof GenericBox(Enum<?> e)) {}
        > Error: JsEnum 'MyJsEnum' cannot be pattern matched against 'Enum<?>'.
            if (o instanceof CustomBox(Comparable<?> comparable)) {}
        > Error: Custom-valued JsEnum 'JsEnumWithCustomValue' cannot be pattern matched against 'Comparable<?>'.
            if (o instanceof Pair(Box(Enum<?> e), Box(var unused)) && e.ordinal() == 0) {}
        > Error: JsEnum 'MyJsEnum' cannot be pattern matched against 'Enum<?>'.
            switch (o) {
              case Box x when x.e() instanceof Enum<?> e -> {}
        > Error: JsEnum 'MyJsEnum' cannot be pattern matched against 'Enum<?>'.
              default -> {}
            }
          }
        }
        """);
  }

  public void testJsEnumInstanceofPatternSucceeds() {
    assertTranspileSucceeds(
            "test.Main",
            """
            import java.io.Serializable;
            import jsinterop.annotations.*;
            public class Main {
              @JsEnum enum MyJsEnum {A, B}
              @JsEnum(hasCustomValue = true) enum JsEnumWithCustomValue {
                A(1),
                B(2);
                int value;
                JsEnumWithCustomValue(int value) { this.value = value; }
              }
              record Box(MyJsEnum e) {}
              record CustomBox(JsEnumWithCustomValue e) {}
              private static void main(MyJsEnum m, JsEnumWithCustomValue c, Box b, Object o) {
                if (m instanceof MyJsEnum e) {}
                if (m instanceof Comparable<?> comparable) {}
                if (m instanceof Object object) {}
                if (c instanceof Serializable serializable) {}
                if (b instanceof Box(MyJsEnum e)) {}
                if (b instanceof Box(var e)) {}
                if (b instanceof Box(Object e)) {}
                if (o instanceof Box(Comparable<?> comparable)) {}
                if (o instanceof CustomBox(Object object)) {}
              }
            }
            """)
        .assertNoWarnings();
  }

  public void testJsEnumSwitchPatternFails() {
    assertWithInlineMessages(
        "test.Main",
        """
        import jsinterop.annotations.*;
        public class Main {
          @JsEnum enum MyJsEnum {A, B}
          @JsEnum(hasCustomValue = true) enum JsEnumWithCustomValue {
            A(1),
            B(2);
            int value;
            JsEnumWithCustomValue(int value) { this.value = value; }
          }
          record Box(MyJsEnum e) {}
          record CustomBox(JsEnumWithCustomValue e) {}
          record Pair(Object first, Box second) {}
          record GenericBox<T>(T value) {}
          private static String main(
              MyJsEnum m, JsEnumWithCustomValue c, Box b, GenericBox<MyJsEnum> g, Object o) {
            String s =
                switch (m) {
                  case Enum<?> e -> e.name();
        > Error: JsEnum 'MyJsEnum' cannot be pattern matched against 'Enum<?>'.
                };
            switch (c) {
              case Comparable<?> comparable -> {}
        > Error: Custom-valued JsEnum 'JsEnumWithCustomValue' cannot be pattern matched against 'Comparable<?>'.
            }
            switch (b) {
              case Box(Enum<?> e) -> {}
        > Error: JsEnum 'MyJsEnum' cannot be pattern matched against 'Enum<?>'.
            }
            switch (g) {
              case GenericBox<MyJsEnum>(Enum<?> e) -> {}
        > Error: JsEnum 'MyJsEnum' cannot be pattern matched against 'Enum<?>'.
            }
            switch (g) {
              case GenericBox(Enum<?> e) -> {}
        > Error: JsEnum 'MyJsEnum' cannot be pattern matched against 'Enum<?>'.
            }
            int i =
                switch (new CustomBox(c)) {
                  case CustomBox(Comparable<JsEnumWithCustomValue> comparable) ->
        > Error: Custom-valued JsEnum 'JsEnumWithCustomValue' cannot be pattern matched against 'Comparable<JsEnumWithCustomValue>'.
                      comparable.compareTo(c);
                };
            switch (o) {
              case Pair(Box(Enum<?> e), var unused) when e.ordinal() == 0 -> {}
        > Error: JsEnum 'MyJsEnum' cannot be pattern matched against 'Enum<?>'.
              default -> {}
            }
            return s;
          }
        }
        """);
  }

  public void testJsEnumSwitchPatternSucceeds() {
    assertTranspileSucceeds(
            "test.Main",
            """
            import java.io.Serializable;
            import jsinterop.annotations.*;
            public class Main {
              @JsEnum enum MyJsEnum {A, B}
              @JsEnum(hasCustomValue = true) enum JsEnumWithCustomValue {
                A(1),
                B(2);
                int value;
                JsEnumWithCustomValue(int value) { this.value = value; }
              }
              record Box(MyJsEnum e) {}
              record CustomBox(JsEnumWithCustomValue e) {}
              record Pair(Object first, Box second) {}
              private static void main(MyJsEnum m, JsEnumWithCustomValue c, Box b, Object o) {
                switch (m) {
                  case Comparable<?> comparable -> {}
                }
                switch (m) {
                  case Object object -> {}
                }
                switch (c) {
                  case Serializable serializable -> {}
                }
                switch (b) {
                  case Box(var e) -> {}
                }
                switch (o) {
                  case Pair(Box(MyJsEnum e), var unused) -> {}
                  case Box(Object e) -> {}
                  case CustomBox(Object e) -> {}
                  default -> {}
                }
              }
            }
            """)
        .assertNoWarnings();
  }

  public void testJsEnumParameterizationSucceeds() {
    assertTranspileSucceeds(
            "test.MyJsEnum",
            """
            import java.io.Serializable;
            import java.util.*;
            import jsinterop.annotations.*;
            interface ComparableList<C extends Comparable<C>> {}
            interface AnyComparableList<C extends Comparable<?>> {}
            interface SerializableList<S extends Serializable> {}
            class Upcaster<A, B extends A, C extends B> {
              A cast(C c) { return c; }
            }
            class Box<U> {
              <T extends U> U convert(T t) { return t; }
            }
            @JsEnum enum MyJsEnum { A }
            @JsEnum(isNative = true) enum Native { A }
            @JsEnum(hasCustomValue = true) enum CustomValued {
              A(1);
              int value;
              CustomValued(int value) { this.value = value; }
            }
            class Main {
              static <A, B extends A, C extends B> A upcast(C c) { return c; }
              List<MyJsEnum> myJsEnumList = null;
              List<? extends MyJsEnum> wildcardList = null;
              Map<MyJsEnum, List<Native>> map = null;
              ComparableList<MyJsEnum> comparableList = null;
              ComparableList<? extends MyJsEnum> wildcardComparableList = null;
              ComparableList<? super MyJsEnum> superComparableList = null;
              ComparableList<Native> nativeComparableList = null;
              SerializableList<CustomValued> serializableList = null;
              Upcaster<Comparable<?>, Comparable<?>, MyJsEnum> comparableUpcaster =
                  new Upcaster<>();
              Upcaster<Comparable<?>, MyJsEnum, MyJsEnum> chainedComparableUpcaster =
                  new Upcaster<>();
              Class<MyJsEnum> clazz = MyJsEnum.class;
              Comparator<MyJsEnum> comparator = (a, b) -> a.compareTo(b);
              <J extends MyJsEnum> void acceptsJsEnumBoundedComparableList(
                  AnyComparableList<J> p) {}
              <T extends MyJsEnum & Comparable<MyJsEnum>> void comparableJsEnumIntersection() {}
              <T extends CustomValued & Serializable> void serializableCustomValuedIntersection() {}
              Object intersectionCasts(Object o) {
                o = (MyJsEnum & Comparable<MyJsEnum>) o;
                return (CustomValued & Serializable) o;
              }
              void dependentCalls() {
                Comparable<?> c = Main.<Comparable<?>, Comparable<?>, MyJsEnum>upcast(MyJsEnum.A);
                Comparable<?> c2 = new Box<Comparable<?>>().convert(MyJsEnum.A);
              }
            }
            class ImplementsComparableList implements ComparableList<MyJsEnum> {}
            """)
        .assertNoWarnings();
  }

  public void testJsEnumParameterizationFails() {
    assertWithInlineMessages(
        "test.MyJsEnum",
        """
        import java.io.Serializable;
        import java.util.*;
        import jsinterop.annotations.*;
        interface EnumList<E extends Enum<E>> {}
        interface ComparableList<C extends Comparable<C>> {}
        interface AnyEnumList<E extends Enum<?>> {}
        class EnumHolder<E extends Enum<E>> {
          E e;
          static <E extends Enum<E>> EnumHolder<E> create() { return null; }
        }
        class Upcaster<A, B extends A, C extends B> {
          B b;
          B getB() { return b; }
        }
        class CollectionBound<A, B extends Collection<? extends A>> {}
        class Outer<U> {
          class Inner<T extends U> {}
        }
        interface Supplier<T> {
          T get();
        }
        class GenericBase<T> {
          public T get() { return null; }
        }
        class Super<U, T extends U> extends GenericBase<T> implements Supplier<U> {}
        @JsEnum enum MyJsEnum { A }
        @JsEnum(hasCustomValue = true) enum CustomValued {
          A(1);
          int value;
          CustomValued(int value) { this.value = value; }
        }
        class Main {
          EnumList<MyJsEnum> myJsEnumList = null;
        > Error: Field 'Main.myJsEnumList' cannot be of type 'EnumList<MyJsEnum>'.
          EnumList<? extends MyJsEnum> wildcardList = null;
        > Error: Field 'Main.wildcardList' cannot be of type 'EnumList<?>'.
          EnumList<? super MyJsEnum> superWildcardList = null;
        > Error: Field 'Main.superWildcardList' cannot be of type 'EnumList<?>'.
          List<EnumList<MyJsEnum>> nestedList = null;
        > Error: Field 'Main.nestedList' cannot be of type 'List<EnumList<MyJsEnum>>'.
          List<? extends EnumList<MyJsEnum>> wildcardNestedList = null;
        > Error: Field 'Main.wildcardNestedList' cannot be of type 'List<?>'.
          ComparableList<CustomValued> customValuedList = null;
        > Error: Field 'Main.customValuedList' cannot be of type 'ComparableList<CustomValued>'.
          ComparableList<? extends CustomValued> wildcardCustomValuedList = null;
        > Error: Field 'Main.wildcardCustomValuedList' cannot be of type 'ComparableList<?>'.
          ComparableList<? super CustomValued> superCustomValuedList = null;
        > Error: Field 'Main.superCustomValuedList' cannot be of type 'ComparableList<?>'.
          Upcaster<Enum<?>, Enum<?>, MyJsEnum> upcasterField = null;
        > Error: Field 'Main.upcasterField' cannot be of type 'Upcaster<Enum<?>, Enum<?>, MyJsEnum>'.
          Upcaster<? super Enum<?>, ? super Enum<?>, ? super MyJsEnum> wildcardUpcasterField = null;
        > Error: Field 'Main.wildcardUpcasterField' cannot be of type 'Upcaster<?, ?, ?>'.
          CollectionBound<Enum<?>, List<MyJsEnum>> collectionBoundField = null;
        > Error: Field 'Main.collectionBoundField' cannot be of type 'CollectionBound<Enum<?>, List<MyJsEnum>>'.
          Outer<Enum<?>>.Inner<MyJsEnum> innerField = null;
        > Error: Field 'Main.innerField' cannot be of type 'Inner<MyJsEnum, Enum<?>>'.
          void acceptsEnumList(EnumList<MyJsEnum> p) {}
        > Error: Parameter 'p' in 'void Main.acceptsEnumList(EnumList<MyJsEnum> p)' cannot be of type 'EnumList<MyJsEnum>'.
          <J extends MyJsEnum> void acceptsJsEnumBoundedList(AnyEnumList<J> p) {}
        > Error: Parameter 'p' in 'void Main.acceptsJsEnumBoundedList(AnyEnumList<J> p)' cannot be of type 'AnyEnumList<J>'.
          <T extends EnumHolder<MyJsEnum>> void boundedMethod() {
        > Error: Bound of type parameter 'T' of 'void Main.boundedMethod()' cannot be of type 'EnumHolder<MyJsEnum>'.
            class Local {} // Should not re-report enclosing type parameter.
          }
          <T extends Serializable & EnumList<MyJsEnum>> void intersectionBoundedMethod() {}
        > Error: Bound of type parameter 'T' of 'void Main.intersectionBoundedMethod()' cannot be of type '(Serializable & EnumList<MyJsEnum>)'.
          <T extends CustomValued & Comparable<CustomValued>>
              void customValuedComparableIntersectionBoundedMethod() {}
        > Error: Bound of type parameter 'T' of 'void Main.customValuedComparableIntersectionBoundedMethod()' cannot be of type '(CustomValued & Comparable<CustomValued>)'.
          <T> void acceptsGeneric(T p) {}
          <T extends Enum<?>> void acceptsEnumBounded(T p) {}
          void m() {
            EnumHolder<MyJsEnum> holder = new EnumHolder<>();
        > Error: Variable 'holder' cannot be of type 'EnumHolder<MyJsEnum>'.
        > Error: Object creation 'new EnumHolder.<init>()' cannot be of type 'EnumHolder<MyJsEnum>'.
            holder.e = MyJsEnum.A;
        > Error: Reference to field 'EnumHolder<MyJsEnum>.e' cannot be of type 'MyJsEnum'.
            Object o = EnumHolder.<MyJsEnum>create();
        > Error: Type argument for 'E' of 'EnumHolder<MyJsEnum> EnumHolder.create()' cannot be of type 'MyJsEnum'.
            o = (EnumHolder<MyJsEnum>) o;
        > Error: Cannot cast to type 'EnumHolder<MyJsEnum>'.
            o = (Enum<MyJsEnum> & Comparable<MyJsEnum>) o;
        > Error: Cannot cast to type '(Enum<MyJsEnum> & Comparable<MyJsEnum>)'.
            o = (CustomValued & Comparable<CustomValued>) o;
        > Error: Cannot cast to type '(CustomValued & Comparable<CustomValued>)'.
            o = (ComparableList<CustomValued> & Serializable) o;
        > Error: Cannot cast to type '(ComparableList<CustomValued> & Serializable)'.
            var interHolder = (Serializable & EnumList<MyJsEnum>) o;
        > Error: Variable 'interHolder' cannot be of type '(Serializable & EnumList<MyJsEnum>)'.
        > Error: Cannot cast to type '(Serializable & EnumList<MyJsEnum>)'.
            acceptsGeneric(interHolder);
        > Error: Type argument for 'T' of 'void Main.acceptsGeneric(Serializable)' cannot be of type '(Serializable & EnumList<MyJsEnum>)'.
            acceptsEnumBounded((MyJsEnum & Serializable) o);
        > Error: Type argument for 'T' of 'void Main.acceptsEnumBounded(MyJsEnum)' cannot be of type '(MyJsEnum & Serializable)'.
            o = new EnumHolder<MyJsEnum>() {};
        > Error: Supertype of '<anonymous> extends EnumHolder<MyJsEnum>' cannot be of type 'EnumHolder<MyJsEnum>'.
            Upcaster<Enum<?>, MyJsEnum, MyJsEnum> upcaster = new Upcaster<>();
        > Error: Variable 'upcaster' cannot be of type 'Upcaster<Enum<?>, MyJsEnum, MyJsEnum>'.
        > Error: Object creation 'new Upcaster.<init>()' cannot be of type 'Upcaster<Enum<?>, MyJsEnum, MyJsEnum>'.
            upcaster.b = MyJsEnum.A;
        > Error: Reference to field 'Upcaster<Enum<?>, MyJsEnum, MyJsEnum>.b' cannot be of type 'MyJsEnum'.
            upcaster.getB();
        > Error: Returned type in call to method 'MyJsEnum Upcaster.getB()' cannot be of type 'MyJsEnum'.
          }
        }
        class SubHolder extends EnumHolder<MyJsEnum> {}
        > Error: Supertype of 'SubHolder' cannot be of type 'EnumHolder<MyJsEnum>'.
        class Sub extends Super<Enum<?>, MyJsEnum> {}
        > Error: Supertype of 'Sub' cannot be of type 'Super<Enum<?>, MyJsEnum>'.
        class BoundedHolder<T extends EnumHolder<MyJsEnum>> {
        > Error: Bound of type parameter 'T' of 'BoundedHolder' cannot be of type 'EnumHolder<MyJsEnum>'.
          class Inner {} // Should not re-report enclosing type parameter.
          <T2 extends EnumHolder<MyJsEnum>> void m() {
        > Error: Bound of type parameter 'T2' of 'void BoundedHolder.m()' cannot be of type 'EnumHolder<MyJsEnum>'.
            class Local<T3 extends EnumHolder<MyJsEnum>> {
        > Error: Bound of type parameter 'T3' of 'Local' cannot be of type 'EnumHolder<MyJsEnum>'.
              <T4 extends EnumHolder<MyJsEnum>> void n() {
        > Error: Bound of type parameter 'T4' of 'void Local.n()' cannot be of type 'EnumHolder<MyJsEnum>'.
                class NestedLocal<T5> {} // Should not re-report enclosing type parameters.
              }
            }
          }
        }
        """);
  }

  public void testJsEnumTypeArgumentAssignmentSucceeds() {
    assertTranspileSucceeds(
            "test.Main",
            """
            import java.io.Serializable;
            import java.util.*;
            import jsinterop.annotations.*;
            public class Main {
              @JsEnum enum MyJsEnum { A }
              @JsEnum(isNative = true) enum Native { A }
              @JsEnum(hasCustomValue = true) enum CustomValued {
                A(1);
                int value;
                CustomValued(int value) { this.value = value; }
              }
              private static <T> void acceptsList(List<T> l) {}
              private static <T extends Comparable<T>> void acceptsComparableBoundedList(List<T> l) {}
              private static <T extends MyJsEnum> void jsEnumBoundedMethod() {
                Object anon = new Object() {}; // Should not check enclosing type parameter.
              }
              private static void main() {
                List<MyJsEnum> myJsEnumList = new ArrayList<>();
                List<?> l1 = myJsEnumList;
                List<? extends Object> l2 = myJsEnumList;
                List<? extends Serializable> l3 = new ArrayList<CustomValued>();
                List<? extends Comparable<?>> l4 = myJsEnumList;
                l4 = new ArrayList<Native>();
                List<? super MyJsEnum> l5 = new ArrayList<Object>();
                Collection<? extends MyJsEnum> l6 = myJsEnumList;
                Collection<MyJsEnum> myJsEnumCollection = myJsEnumList;
                l4 = (List<? extends Comparable<?>>) myJsEnumCollection;
                Map<String, ? extends List<? extends Comparable<?>>> m =
                    new HashMap<String, List<MyJsEnum>>();
                acceptsList(myJsEnumList);
                acceptsComparableBoundedList(myJsEnumList);
                Comparator<Object> byObject = null;
                myJsEnumList.sort(byObject);
                Comparator<Comparable<?>> byComparable = null;
                myJsEnumList.sort(byComparable);
                Comparator<? super MyJsEnum> c = byObject;
              }
            }
            """)
        .assertNoWarnings();
  }

  public void testJsEnumTypeArgumentAssignmentFails() {
    assertWithInlineMessages(
        "test.Main",
        """
        import java.util.*;
        import jsinterop.annotations.*;
        public class Main {
          @JsEnum enum MyJsEnum { A }
          @JsEnum(isNative = true) enum Native { A }
          @JsEnum(hasCustomValue = true) enum CustomValued {
            A(1);
            int value;
            CustomValued(int value) { this.value = value; }
          }
          interface SubComparator<T> extends Comparator<T> {}
          interface Getter {
            List<? extends Enum<?>> get();
          }
          static class JsEnumGetter implements Getter {
            @Override
            public List<MyJsEnum> get() { return null; }
        > Error: Method 'List<MyJsEnum> JsEnumGetter.get()' cannot override method 'List<?> Getter.get()' with a JsEnum return type.
          }
          interface Supplier<T> {
            T get();
          }
          static class JsEnumListSupplier implements Supplier<List<? extends Enum<?>>> {
            @Override
            public List<MyJsEnum> get() { return null; }
        > Error: Method 'List<MyJsEnum> JsEnumListSupplier.get()' cannot override method 'T Supplier.get()' with a JsEnum return type.
          }
          static class JsEnumListBase {
            public List<MyJsEnum> get() { return null; }
          }
          static class AccidentalJsEnumGetter extends JsEnumListBase implements Getter {}
        > Error: Method 'List<MyJsEnum> JsEnumListBase.get()' cannot override method 'List<?> Getter.get()' with a JsEnum return type.
          interface JsEnumListGetter {
            List<MyJsEnum> get();
          }
          interface CombinedJsEnumListGetter extends Getter, JsEnumListGetter {}
        > Error: Method 'List<MyJsEnum> JsEnumListGetter.get()' cannot override method 'List<?> Getter.get()' with a JsEnum return type.
          private static <T extends Enum<T>> void acceptsEnumBoundedList(List<T> l) {}
          private static <L1 extends List<? extends Enum<?>>, L2 extends L1>
              void acceptsEnumWildcardBoundedList(L2 l) {}
          private static void acceptsEnumWildcardList(List<? extends Enum<?>> l) {}
          private static List<? extends Enum<?>> returnsEnumWildcardList() {
        > Error: 'ArrayList<MyJsEnum>' cannot be assigned to 'List<?>'.
            return new ArrayList<MyJsEnum>();
          }
          private static <J extends MyJsEnum> void passesJsEnumBoundedList(List<J> l) {
            acceptsEnumWildcardList(l);
        > Error: 'List<J>' cannot be assigned to 'List<?>'.
          }
          private static <L extends List<MyJsEnum>> void passesJsEnumListBoundedT(L l) {
            acceptsEnumWildcardList(l);
        > Error: 'L' cannot be assigned to 'List<?>'.
          }
          private static <L1 extends List<? extends Enum<?>>, L2 extends L1>
              void castsToEnumWildcardListBoundedT(List<MyJsEnum> myJsEnumList) {
            Object o = (L2) myJsEnumList;
        > Error: 'List<MyJsEnum>' cannot be cast to 'L2'.
          }
          private static void main() {
            List<MyJsEnum> myJsEnumList = new ArrayList<>();
            List<CustomValued> customValuedList = new ArrayList<>();
            List<? extends Enum> l1 = new ArrayList<MyJsEnum>();
        > Error: 'ArrayList<MyJsEnum>' cannot be assigned to 'List<?>'.
            List<? extends Enum<?>> l2 = myJsEnumList;
        > Error: 'List<MyJsEnum>' cannot be assigned to 'List<?>'.
            l2 = new ArrayList<Native>();
        > Error: 'ArrayList<Native>' cannot be assigned to 'List<?>'.
            List<? extends MyJsEnum> wildcardList = myJsEnumList;
            l2 = wildcardList;
        > Error: 'List<?>' cannot be assigned to 'List<?>'.
            Object o = (List<? extends Enum<?>>) myJsEnumList;
        > Error: 'List<MyJsEnum>' cannot be cast to 'List<?>'.
            Collection<MyJsEnum> myJsEnumCollection = myJsEnumList;
            o = (List<? extends Enum<?>>) myJsEnumCollection;
        > Error: 'Collection<MyJsEnum>' cannot be cast to 'List<?>'.
            Queue<MyJsEnum> myJsEnumQueue = null;
            o = (List<? extends Enum<?>>) myJsEnumQueue;
        > Error: 'Queue<MyJsEnum>' cannot be cast to 'List<?>'.
            record Box<T>(T value) {}
            Box<MyJsEnum> myJsEnumBox = new Box<>(MyJsEnum.A);
            if (myJsEnumBox instanceof Box<? extends Enum<?>>(var unused)) {}
        > Error: 'Box<MyJsEnum>' cannot be pattern matched against 'Box<?>'.
            Class<? extends Enum<?>> clazz = MyJsEnum.class;
        > Error: 'Class<MyJsEnum>' cannot be assigned to 'Class<?>'.
            List<? extends Comparable<?>> l3 = customValuedList;
        > Error: 'List<CustomValued>' cannot be assigned to 'List<?>'.
            Map<String, ? extends List<? extends Enum<?>>> m = new HashMap<String, List<MyJsEnum>>();
        > Error: 'HashMap<String, List<MyJsEnum>>' cannot be assigned to 'Map<String, ?>'.
            acceptsEnumWildcardList(myJsEnumList);
        > Error: 'List<MyJsEnum>' cannot be assigned to 'List<?>'.
            acceptsEnumBoundedList(myJsEnumList);
        > Error: Type argument for 'T' of 'void Main.acceptsEnumBoundedList(List)' cannot be of type 'MyJsEnum'.
            acceptsEnumWildcardBoundedList(myJsEnumList);
        > Error: Type argument for 'L1' of 'void Main.acceptsEnumWildcardBoundedList(List)' cannot be of type 'List<MyJsEnum>'.
        > Error: Type argument for 'L2' of 'void Main.acceptsEnumWildcardBoundedList(List)' cannot be of type 'List<MyJsEnum>'.
            Comparator<Enum<?>> byOrdinal = (a, b) -> a.ordinal() - b.ordinal();
            myJsEnumList.sort(byOrdinal);
        > Error: 'Comparator<Enum<?>>' cannot be assigned to 'Comparator<?>'.
            Comparator<? super MyJsEnum> c1 = byOrdinal;
        > Error: 'Comparator<Enum<?>>' cannot be assigned to 'Comparator<?>'.
            Comparator<? super Enum<?>> superEnumComparator = byOrdinal;
            Comparator<? super MyJsEnum> c2 = superEnumComparator;
        > Error: 'Comparator<?>' cannot be assigned to 'Comparator<?>'.
            o = (SubComparator<? super MyJsEnum>) byOrdinal;
        > Error: 'Comparator<Enum<?>>' cannot be cast to 'SubComparator<?>'.
            Comparator<List<? extends Enum<?>>> byFirstOrdinal =
                (a, b) -> a.get(0).ordinal() - b.get(0).ordinal();
            Comparator<? super List<MyJsEnum>> c3 = byFirstOrdinal;
        > Error: 'Comparator<List<?>>' cannot be assigned to 'Comparator<?>'.
            Comparator<? super List<? extends Enum<?>>> superListComparator = byFirstOrdinal;
            Comparator<? super List<MyJsEnum>> c4 = superListComparator;
        > Error: 'Comparator<?>' cannot be assigned to 'Comparator<?>'.
            List<? super List<? extends Enum<?>>> superEnumListList = new ArrayList<>();
            superEnumListList.add(myJsEnumList);
        > Error: 'List<MyJsEnum>' cannot be assigned to '<captured wildcard>'.
            Comparator<Comparable<?>> byComparable = null;
            customValuedList.sort(byComparable);
        > Error: 'Comparator<Comparable<?>>' cannot be assigned to 'Comparator<?>'.
          }
        }
        """);
  }

  public void testJsEnumParameterAssignmentFails() {
    assertWithInlineMessages(
        "test.Main",
        """
        import java.io.Serializable;
        import java.util.ArrayList;
        import java.util.Collections;
        import java.util.EnumSet;
        import java.util.List;
        import java.util.function.Supplier;
        import jsinterop.annotations.*;
        public class Main {
          @JsEnum(isNative = true) enum Native {A, B}
          @JsEnum enum MyJsEnum {A, B}
          @JsEnum(hasCustomValue = true) enum JsEnumWithCustomValue {
            A(1),
            B(2);
            int value;
            JsEnumWithCustomValue(int value) { this.value = value; }
          }
          interface Holder<U, T extends U> {
            void accept(T t);
          }
          static class Box<U> {
            <T extends U> U convert(T t) { return t; }
          }
          private static <A, B extends A, C extends B> A upcast(C c) { return c; }
          private static void acceptsEnum(Enum e) {}
          private static void acceptsComparable(Comparable c) {}
          private static void acceptsSerializable(Serializable s) {}
          private static <T extends Enum<?>> void acceptsEnumBoundedT(T t) {}
          private static <T extends Enum<T>> void acceptsEnumBoundedTVarargs(T... t) {}
          private static <T extends Comparable<T>> void acceptsComparableBoundedT(T t) {}
          private static <T extends Serializable & Comparable<T>> void acceptsIntersectionBoundedT(
              T t) {}
          private static <T extends Enum<T>> T returnsEnumBoundedT() {
            return null;
          }
          private static void main() {
            acceptsEnum(Native.A);
        > Error: JsEnum 'Native' cannot be assigned to 'Enum'.
            acceptsEnum(MyJsEnum.A);
        > Error: JsEnum 'MyJsEnum' cannot be assigned to 'Enum'.
            acceptsEnum(JsEnumWithCustomValue.A);
        > Error: JsEnum 'JsEnumWithCustomValue' cannot be assigned to 'Enum'.
            acceptsComparable(JsEnumWithCustomValue.A);
        > Error: Custom-valued JsEnum 'JsEnumWithCustomValue' cannot be assigned to 'Comparable'.
            List<Enum> l1 = null; l1.add(MyJsEnum.A);
        > Error: JsEnum 'MyJsEnum' cannot be assigned to 'Enum'.
            acceptsEnumBoundedT(Native.A);
        > Error: Type argument for 'T' of 'void Main.acceptsEnumBoundedT(Native)' cannot be of type 'Native'.
            acceptsEnumBoundedT(MyJsEnum.A);
        > Error: Type argument for 'T' of 'void Main.acceptsEnumBoundedT(MyJsEnum)' cannot be of type 'MyJsEnum'.
            acceptsEnumBoundedT(JsEnumWithCustomValue.A);
        > Error: Type argument for 'T' of 'void Main.acceptsEnumBoundedT(JsEnumWithCustomValue)' cannot be of type 'JsEnumWithCustomValue'.
            acceptsEnumBoundedTVarargs(MyJsEnum.A);
        > Error: Type argument for 'T' of 'void Main.acceptsEnumBoundedTVarargs(MyJsEnum...)' cannot be of type 'MyJsEnum'.
            acceptsComparableBoundedT(JsEnumWithCustomValue.A);
        > Error: Type argument for 'T' of 'void Main.acceptsComparableBoundedT(JsEnumWithCustomValue)' cannot be of type 'JsEnumWithCustomValue'.
            acceptsIntersectionBoundedT(JsEnumWithCustomValue.A);
        > Error: Type argument for 'T' of 'void Main.acceptsIntersectionBoundedT(JsEnumWithCustomValue)' cannot be of type 'JsEnumWithCustomValue'.
            List<JsEnumWithCustomValue> customValuedList = new ArrayList<>();
            Collections.max(customValuedList);
        > Error: Type argument for 'T' of 'JsEnumWithCustomValue Collections.max(Collection)' cannot be of type 'JsEnumWithCustomValue'.
            MyJsEnum e = Main.<MyJsEnum>returnsEnumBoundedT();
        > Error: Type argument for 'T' of 'MyJsEnum Main.returnsEnumBoundedT()' cannot be of type 'MyJsEnum'.
            Supplier<MyJsEnum> supplier = Main::returnsEnumBoundedT;
        > Error: Type argument for 'T' of 'MyJsEnum Main.returnsEnumBoundedT()' cannot be of type 'MyJsEnum'.
            EnumSet.noneOf(MyJsEnum.class);
        > Error: Type argument for 'E' of 'EnumSet<MyJsEnum> EnumSet.noneOf(Class)' cannot be of type 'MyJsEnum'.
            List<? super Enum<?>> superEnumList = new ArrayList<Enum<?>>();
            superEnumList.add(MyJsEnum.A);
        > Error: JsEnum 'MyJsEnum' cannot be assigned to '<captured wildcard>'.
            Holder<Enum<?>, ? super MyJsEnum> superEnumBoundedHolder = null;
        > Error: Variable 'superEnumBoundedHolder' cannot be of type 'Holder<Enum<?>, ?>'.
            superEnumBoundedHolder.accept(MyJsEnum.A);
        > Error: JsEnum 'MyJsEnum' cannot be assigned to '<captured wildcard>'.
            Main.<Enum<?>, Enum<?>, MyJsEnum>upcast(MyJsEnum.A);
        > Error: Type argument for 'C' of 'Enum<?> Main.upcast(MyJsEnum)' cannot be of type 'MyJsEnum'.
            Main.<Enum<?>, MyJsEnum, MyJsEnum>upcast(MyJsEnum.A);
        > Error: Type argument for 'B' of 'Enum<?> Main.upcast(MyJsEnum)' cannot be of type 'MyJsEnum'.
            new Box<Enum<?>>().convert(MyJsEnum.A);
        > Error: Type argument for 'T' of 'Enum<?> Box.convert(MyJsEnum)' cannot be of type 'MyJsEnum'.
          }
          private static <J extends MyJsEnum> void passesJsEnumBoundedT(J j) {
            acceptsEnumBoundedT(j);
        > Error: Type argument for 'T' of 'void Main.acceptsEnumBoundedT(MyJsEnum)' cannot be of type 'J'.
          }
        }
        """);
  }

  public void testJsEnumTypeVariableUsagesFails() {
    assertWithInlineMessages(
        "test.Main",
        """
        import java.util.Arrays;
        import java.util.List;
        import jsinterop.annotations.*;
        public class Main {
          @JsEnum enum MyJsEnum {A, B}
          @JsEnum(hasCustomValue = true) enum JsEnumWithCustomValue {
            A(1),
            B(2);
            int value;
            JsEnumWithCustomValue(int value) { this.value = value; }
          }
          private static <T extends MyJsEnum, C extends JsEnumWithCustomValue> void main(T t, C c) {
            Enum e = t;
        > Error: JsEnum 'T' cannot be assigned to 'Enum'.
            Comparable comparable = c;
        > Error: Custom-valued JsEnum 'C' cannot be assigned to 'Comparable'.
            t.name();
        > Error: JsEnum 'T' does not support 'String Enum.name()'.
          }
          private static <T extends MyJsEnum> void arrays(T[] ts) {
            Object[] objects = ts;
        > Error: JsEnum array 'T[]' cannot be assigned to 'Object[]'.
            Object o = ts;
        > Error: JsEnum array 'T[]' cannot be assigned to 'Object'.
            List<T> list = Arrays.asList(ts);
        > Error: JsEnum array 'T[]' cannot be assigned to 'T[]'.
            T[] clone = ts.clone();
        > Error: Cannot access member of 'Object' with JsEnum array 'T[]'.
          }
        }
        """);
  }

  public void testJsEnumAssignmentSucceeds() {
    assertTranspileSucceeds(
            "test.Main",
            """
            import java.io.Serializable;
            import java.util.ArrayList;
            import java.util.Collections;
            import java.util.List;
            import jsinterop.annotations.*;
            public class Main {
              @JsEnum(isNative = true)
              public enum Native {
                A,
                B;
              }
              @JsEnum enum MyJsEnum {A, B}
              @JsEnum(hasCustomValue = true) enum JsEnumWithCustomValue {
                A(1);
                int value;
                JsEnumWithCustomValue(int value) { this.value = value; }
              }
              private static void acceptsObject(Object o) {}
              private static void acceptsSerializable(Serializable s) {}
              private static void acceptsComparable(Comparable c) {}
              private static void acceptsMyJsEnum(MyJsEnum c) {}
              private static <T> void acceptsT(T t) {}
              private static <T extends Serializable> void acceptsSerializableBoundedT(T t) {}
              private static <T extends Comparable<T>> void acceptsComparableBoundedT(T t) {}
              private static <T extends Serializable & Comparable<T>>
                  void acceptsIntersectionBoundedT(T t) {}
              private static <T extends MyJsEnum> void typeVariableCasts(T t, MyJsEnum e) {
                // Casts between JsEnums with the same erasure are allowed.
                e = (MyJsEnum) t;
                t = (T) e;
              }
              private static void main() {
                {
                  Object o = Native.A;
                  acceptsObject(Native.A);
                  Serializable s = MyJsEnum.A;
                  acceptsSerializable(Native.A);
                  Comparable c = Native.A;
                  acceptsComparable(Native.A);
                  List<Native> l1 = null; l1.add(Native.A);
                  List<Object> l2 = null; l2.add(Native.A);
                  List<? extends Serializable> l3 = new ArrayList<Native>();
                }
                {
                  Object o = MyJsEnum.A;
                  acceptsObject(MyJsEnum.A);
                  Serializable s = MyJsEnum.A;
                  acceptsSerializable(MyJsEnum.A);
                  Comparable c = MyJsEnum.A;
                  acceptsComparable(MyJsEnum.A);
                  MyJsEnum myJsEnum = MyJsEnum.A;
                  acceptsMyJsEnum(MyJsEnum.A);
                  o = (Object) MyJsEnum.A;
                  o = (Serializable) MyJsEnum.A;
                  o = (Comparable<?>) MyJsEnum.A;
                  o = (MyJsEnum) MyJsEnum.A;
                  myJsEnum = (MyJsEnum) o;
                  myJsEnum = (MyJsEnum & Comparable<MyJsEnum>) myJsEnum;
                  List<MyJsEnum> l1 = null; l1.add(MyJsEnum.A);
                  List<Object> l2 = null; l2.add(MyJsEnum.A);
                  List<? extends Serializable> l3 = new ArrayList<MyJsEnum>();
                  acceptsT(MyJsEnum.A);
                  acceptsSerializableBoundedT(MyJsEnum.A);
                  acceptsComparableBoundedT(MyJsEnum.A);
                  acceptsIntersectionBoundedT(MyJsEnum.A);
                  Collections.max(new ArrayList<MyJsEnum>());
                  List<? super MyJsEnum> superMyJsEnumList = new ArrayList<Object>();
                  superMyJsEnumList.add(MyJsEnum.A);
                }
                {
                  Object o = JsEnumWithCustomValue.A;
                  Serializable s = JsEnumWithCustomValue.A;
                }
              }
            }
            """)
        .assertNoWarnings();
  }

  // TODO(b/577834252): Remove once Truth or callers are migrated.
  public void testCustomValuedJsEnumTruth() {
    assertWithInlineMessages(
        "com.google.common.truth.Subject",
        """
        public class Subject {
          public void isEqualTo(Object other) {}
        }
        """,
        "com.google.common.truth.ComparableSubject",
        """
        public class ComparableSubject<T extends Comparable<?>> extends Subject {}
        """,
        "com.google.common.truth.StandardSubjectBuilder",
        """
        public class StandardSubjectBuilder {
          public final <ComparableT extends Comparable<?>>
              ComparableSubject<ComparableT> that(ComparableT actual) {
            return null;
          }
          public final Subject that(Object actual) {
            return null;
          }
        }
        """,
        "com.google.common.truth.Truth",
        """
        public final class Truth {
          public static <ComparableT extends Comparable<?>>
              ComparableSubject<ComparableT> assertThat(ComparableT actual) {
            return null;
          }
          public static Subject assertThat(Object actual) {
            return null;
          }
          public static <T> Subject assertThat(T[] actual) {
            return null;
          }
          public static StandardSubjectBuilder assertWithMessage(String message) {
            return null;
          }
        }
        """,
        "test.Main",
        """
        import com.google.common.truth.ComparableSubject;
        import com.google.common.truth.Truth;
        import jsinterop.annotations.JsEnum;
        public class Main {
          @JsEnum(hasCustomValue = true)
          enum CustomValued {
            A(1),
            B(2);
            int value;
            CustomValued(int value) {
              this.value = value;
            }
          }
          abstract class EnumHolder<E extends Enum<E>> implements Comparable<EnumHolder<E>> {}
          @SuppressWarnings({"rawtypes", "unchecked"})
          private static <C extends CustomValued> void main(
              C c, Comparable rawComparable, EnumHolder rawHolder) {
            Truth.assertThat(CustomValued.A).isEqualTo(CustomValued.B);
            Truth.assertThat(c).isEqualTo(CustomValued.A);
            Truth.assertWithMessage("msg").that(CustomValued.A).isEqualTo(CustomValued.B);

            ComparableSubject<CustomValued> s = Truth.assertThat(CustomValued.A);
        > Error: Variable 's' cannot be of type 'ComparableSubject<CustomValued>'.
            Truth.assertThat(new CustomValued[0]);
        > Error: JsEnum array 'CustomValued[]' cannot be assigned to 'T[]'.
            Truth.<Comparable<CustomValued>>assertThat(CustomValued.A);
        > Error: Custom-valued JsEnum 'CustomValued' cannot be assigned to 'Comparable<CustomValued>'.
            Truth.<Comparable<CustomValued[]>>assertThat(rawComparable);
        > Error: Type argument for 'ComparableT' of 'ComparableSubject Truth.assertThat(Comparable)' cannot be of type 'Comparable<CustomValued[]>'.
            Truth.<EnumHolder<CustomValued>>assertThat(rawHolder);
        > Error: Type argument for 'ComparableT' of 'ComparableSubject Truth.assertThat(EnumHolder)' cannot be of type 'EnumHolder<CustomValued>'.
          }
        }
        """);
  }

  public void testJsEnumArraysSucceeds() {
    assertTranspileSucceeds(
            "Main",
            """
            import java.util.List;
            import java.util.function.Function;
            import jsinterop.annotations.*;
            public class Main<T> {
              @JsEnum enum MyJsEnum {A, B}
              MyJsEnum[] myJsEnum;
              private static void acceptsJsEnumArray(MyJsEnum[] p) {}
              private static void acceptsJsEnumVarargs(MyJsEnum... p) {}
              private static void acceptsJsEnumVarargsArray(MyJsEnum[]... p) {}
              private static <T> void acceptsTVarargs(T... p) {}
              private static <T extends MyJsEnum> void acceptsJsEnumTypeVariableVarargs(T... p) {
                T[] array = p;
              }
              private static <U extends MyJsEnum> void acceptsJsEnumTypeVariableArray(U[] p) {}
              private static <T extends MyJsEnum> void forwardsJsEnumTypeVariableArray(T[] p) {
                acceptsJsEnumTypeVariableArray(p);
                acceptsJsEnumTypeVariableVarargs(p);
              }
              private static <S extends MyJsEnum, T extends S> S[] widensJsEnumTypeVariableArray(
                  T[] p) {
                return p;
              }
              interface JsEnumTypeVariableArrayConsumer {
                <T extends MyJsEnum> int consume(T[] p);
                <T extends MyJsEnum> int consumeVarargs(T... p);
                <T extends MyJsEnum> T[] produce(T[] p);
              }
              static class JsEnumTypeVariableArrayConsumerImpl
                  implements JsEnumTypeVariableArrayConsumer {
                public <T extends MyJsEnum> int consume(T[] p) { return 0; }
                public <T extends MyJsEnum> int consumeVarargs(T... p) { return 0; }
                public <T extends MyJsEnum> T[] produce(T[] p) { return p; }
              }
              private static <T extends MyJsEnum> MyJsEnum[] toJsEnumArray(T[] p) {
                return p;
              }
              private static <T extends MyJsEnum> MyJsEnum[][] toJsEnumArrayArray(T[][] p) {
                return p;
              }
              @SuppressWarnings("unchecked")
              private static <T extends MyJsEnum> T[] fromJsEnumArray(MyJsEnum[] p) {
                return (T[]) p;
              }
              private static MyJsEnum[] returnsJsEnumArray() { return null; }
              static class ParametricConstructorVarargs<E> {
                ParametricConstructorVarargs(E... p) {}
              }
              interface JsEnumArrayGetter {
                MyJsEnum[] get();
              }
              private static void arrays() {
                Object[] array = null;
                array[0] = MyJsEnum.A;
                List<MyJsEnum> l = null;
                List<MyJsEnum>[] ll = null;
                List<? extends Comparable<?>>[] comparableLists = ll;
                Object[] oarr = l.toArray();
                MyJsEnum[] arr = null;
                MyJsEnum[][] arr2 = null;
                acceptsJsEnumArray(new MyJsEnum[0]);
                acceptsJsEnumVarargs(new MyJsEnum[0]);
                acceptsJsEnumVarargsArray(new MyJsEnum[0]);
                // We generally disallow assignment of JsEnum arrays to generic T[]. However, we
                // specifically make an exception for varargs (we change the type of the passed array to
                // Object[] in a desugaring pass, JsEnums are allowed as elements of Object[]).
                acceptsTVarargs(MyJsEnum.A, MyJsEnum.B);
                acceptsJsEnumTypeVariableVarargs(MyJsEnum.A, MyJsEnum.B);
                acceptsJsEnumTypeVariableVarargs(new MyJsEnum[0]);
                new ParametricConstructorVarargs<>(MyJsEnum.A, MyJsEnum.B);
                MyJsEnum e = returnsJsEnumArray()[0];
                JsEnumArrayGetter arrayGetter = () -> new MyJsEnum[0];
              }
            }
            """)
        .assertNoWarnings();
  }

  public void testJsEnumArrayAssignmentFails() {
    assertWithInlineMessages(
        "Main",
        """
        import jsinterop.annotations.*;
        public class Main {
          @JsEnum enum MyJsEnum {A, B}
          private static void acceptsObjectArray(Object[] p) {}
          private static void tests() {
            Object[] array = new MyJsEnum[0];
        > Error: JsEnum array 'MyJsEnum[]' cannot be assigned to 'Object[]'.
            Object[] array2 = new MyJsEnum[0][];
        > Error: JsEnum array 'MyJsEnum[][]' cannot be assigned to 'Object[]'.
            Object[] array3 = (Object[]) new MyJsEnum[0];
        > Error: JsEnum array 'MyJsEnum[]' cannot be cast to 'Object[]'.
            acceptsObjectArray(new MyJsEnum[0]);
        > Error: JsEnum array 'MyJsEnum[]' cannot be assigned to 'Object[]'.

            Object o = new MyJsEnum[1];
        > Error: JsEnum array 'MyJsEnum[]' cannot be assigned to 'Object'.
            o = (MyJsEnum[]) o;
        > Error: 'Object' cannot be cast to JsEnum array 'MyJsEnum[]'.
        > Error: JsEnum array 'MyJsEnum[]' cannot be assigned to 'Object'.
            String s = "" + new MyJsEnum[1];
        > Error: JsEnum array 'MyJsEnum[]' cannot be assigned to 'Object'.
          }
        }
        """);
  }

  public void testJsEnumArrayBoundsAndSpecializationFails() {
    assertWithInlineMessages(
        "Main",
        """
        import java.io.Serializable;
        import java.util.List;
        import java.util.function.Function;
        import jsinterop.annotations.*;
        public class Main<T> {
          @JsEnum enum MyJsEnum {A, B}
          static class GenericCtor {
            <T> GenericCtor(T t) {}
          }
          T t;
          T[] tArray;
          T[][] tArrayArray;
          List<T> tList;
          List<T[]> tArrayList;
          private static <T> T returnsT() { return null; }
          private static <T> T[] returnsTArray(T t) { return null; }
          private static <T> T[][] returnsTArrayArray(T t) { return null; }
          private static <T> List<T[]> returnsTArrayList(T t) { return null; }
          private static <T> List<T[][]> returnsTArrayArrayList(T t) { return null; }
          private static <E extends Enum<E>> List<E[]> returnsEnumBoundedTArrayList() {
            return null;
          }
          private List<T[]> instanceReturnsTArrayList() { return null; }
          private static <T> void acceptsT(T t) {}
          private static <T> void acceptsTArray(T[] t) {}
          private static <T> void acceptsTArrayArray(T[][] t) {}
          private static <T> void acceptsTVarargs(T... p) {}
          private static void acceptsJsEnumArrayListVarargs(List<MyJsEnum[]>... p) {}
        > Error: Parameter 'p' in 'void Main.acceptsJsEnumArrayListVarargs(List<MyJsEnum[]>... p)' cannot be of type 'List<MyJsEnum[]>[]'.
          private static void tests() {
            Object o = null;
            o = (Function<? extends Object, ? extends Object>) (MyJsEnum[] p1) -> p1;
          > Error: JsEnum array 'MyJsEnum[]' cannot be assigned to 'R'.
            o = (Function<? extends Object, ? extends Object>) (MyJsEnum... p2) -> p2;
          > Error: JsEnum array 'MyJsEnum[]' cannot be assigned to 'R'.
            acceptsT(new MyJsEnum[0]);
          > Error: JsEnum array 'MyJsEnum[]' cannot be assigned to 'T'.
          > Error: Type argument for 'T' of 'void Main.acceptsT(MyJsEnum[])' cannot be of type 'MyJsEnum[]'.
            Main.<MyJsEnum[]>acceptsT(null);
          > Error: Type argument for 'T' of 'void Main.acceptsT(MyJsEnum[])' cannot be of type 'MyJsEnum[]'.
            new <MyJsEnum[]>GenericCtor(null);
          > Error: Type argument for 'T' of 'GenericCtor(MyJsEnum[])' cannot be of type 'MyJsEnum[]'.
            Main.<List<MyJsEnum[]>>acceptsT(null);
          > Error: Type argument for 'T' of 'void Main.acceptsT(List)' cannot be of type 'List<MyJsEnum[]>'.
            acceptsTArray(new MyJsEnum[0]);
          > Error: JsEnum array 'MyJsEnum[]' cannot be assigned to 'T[]'.
            acceptsTArrayArray(new MyJsEnum[0][]);
          > Error: JsEnum array 'MyJsEnum[][]' cannot be assigned to 'T[][]'.
            Main.<MyJsEnum>acceptsTVarargs(new MyJsEnum[0]);
          > Error: JsEnum array 'MyJsEnum[]' cannot be assigned to 'T[]'.
            returnsTArray(MyJsEnum.A);
          > Error: Returned type in call to method 'MyJsEnum[] Main.returnsTArray(MyJsEnum)' cannot be of type 'MyJsEnum[]'.
            returnsTArrayArray(MyJsEnum.A);
          > Error: Returned type in call to method 'MyJsEnum[][] Main.returnsTArrayArray(MyJsEnum)' cannot be of type 'MyJsEnum[][]'.
            returnsTArrayList(MyJsEnum.A);
          > Error: Returned type in call to method 'List<MyJsEnum[]> Main.returnsTArrayList(MyJsEnum)' cannot be of type 'List<MyJsEnum[]>'.
            returnsTArrayArrayList(MyJsEnum.A);
          > Error: Returned type in call to method 'List<MyJsEnum[][]> Main.returnsTArrayArrayList(MyJsEnum)' cannot be of type 'List<MyJsEnum[][]>'.
            // The disallowed type argument is reported instead of the disallowed return type.
            Main.<MyJsEnum>returnsEnumBoundedTArrayList();
          > Error: Type argument for 'E' of 'List<MyJsEnum[]> Main.returnsEnumBoundedTArrayList()' cannot be of type 'MyJsEnum'.
            new Main<MyJsEnum[]>().instanceReturnsTArrayList();
          > Error: Object creation 'new Main.<init>()' cannot be of type 'Main<MyJsEnum[]>'.
          > Error: Returned type in call to method 'List<MyJsEnum[][]> Main.instanceReturnsTArrayList()' cannot be of type 'List<MyJsEnum[][]>'.
            MyJsEnum e;
            e = Main.<MyJsEnum[]>returnsT()[0];
          > Error: Type argument for 'T' of 'MyJsEnum[] Main.returnsT()' cannot be of type 'MyJsEnum[]'.
          > Error: JsEnum array 'MyJsEnum[]' cannot be assigned to 'T'.
            e = new Main<MyJsEnum[]>().t[0];
          > Error: Object creation 'new Main.<init>()' cannot be of type 'Main<MyJsEnum[]>'.
          > Error: Reference to field 'Main<MyJsEnum[]>.t' cannot be of type 'MyJsEnum[]'.
          > Error: JsEnum array 'MyJsEnum[]' cannot be assigned to 'T'.
            e = new Main<MyJsEnum>().tArray[0];
          > Error: Reference to field 'Main<MyJsEnum>.tArray' cannot be of type 'MyJsEnum[]'.
          > Error: JsEnum array 'MyJsEnum[]' cannot be assigned to 'T[]'.
            e = new Main<MyJsEnum>().tArrayArray[0][0];
          > Error: Reference to field 'Main<MyJsEnum>.tArrayArray' cannot be of type 'MyJsEnum[][]'.
          > Error: JsEnum array 'MyJsEnum[][]' cannot be assigned to 'T[][]'.
            e = new Main<MyJsEnum[]>().tList.get(0)[0];
          > Error: Object creation 'new Main.<init>()' cannot be of type 'Main<MyJsEnum[]>'.
          > Error: Reference to field 'Main<MyJsEnum[]>.tList' cannot be of type 'List<MyJsEnum[]>'.
          > Error: Returned type in call to method 'MyJsEnum[] List.get(int)' cannot be of type 'MyJsEnum[]'.
          > Error: JsEnum array 'MyJsEnum[]' cannot be assigned to 'E'.
            e = new Main<MyJsEnum>().tArrayList.get(0)[0];
          > Error: Reference to field 'Main<MyJsEnum>.tArrayList' cannot be of type 'List<MyJsEnum[]>'.
          > Error: Returned type in call to method 'MyJsEnum[] List.get(int)' cannot be of type 'MyJsEnum[]'.
          > Error: JsEnum array 'MyJsEnum[]' cannot be assigned to 'E'.
            List<MyJsEnum[]> list = null;
          > Error: Variable 'list' cannot be of type 'List<MyJsEnum[]>'.
            List<? extends MyJsEnum[]> wildcardList = null;
          > Error: Variable 'wildcardList' cannot be of type 'List<?>'.
            var interList = (Serializable & List<MyJsEnum[]>) null;
          > Error: Variable 'interList' cannot be of type '(Serializable & List<MyJsEnum[]>)'.
          > Error: Cannot cast to type '(Serializable & List<MyJsEnum[]>)'.
            DerivedWithJsEnumArrayField buggy = new DerivedWithJsEnumArrayField();
            e = buggy.arr[0];
          > Error: Reference to field 'BaseWithTArrayField<MyJsEnum>.arr' cannot be of type 'MyJsEnum[]'.
          > Error: JsEnum array 'MyJsEnum[]' cannot be assigned to 'T[]'.
            CombinedGenericArrayGetter<MyJsEnum> combinedArrayGetter = () -> null;
          > Error: Method 'MyJsEnum[] GenericArrayGetter.get()' cannot override method 'Object[] ObjectArrayGetter.get()' with a JsEnum array return type.
            CombinedGenericArrayGetter<? extends MyJsEnum> wildcardArrayGetter = () -> null;
          > Error: Method 'MyJsEnum[] GenericArrayGetter.get()' cannot override method 'Object[] ObjectArrayGetter.get()' with a JsEnum array return type.
          }
        }
        class Derived extends Main<Main.MyJsEnum[]> {
        > Error: Supertype of 'Derived' cannot be of type 'Main<MyJsEnum[]>'.
          // Explicit constructor to test that its implicit `super()` call does not report an
          // additional error on the super constructor's return type.
          Derived() {}
          abstract class NestedImplements implements List<Main.MyJsEnum[]> {}
        > Error: Supertype of 'NestedImplements' cannot be of type 'List<MyJsEnum[]>'.
        }
        class BoundedByJsEnumArrayList<T extends List<Main.MyJsEnum[]>> {
        > Error: Bound of type parameter 'T' of 'BoundedByJsEnumArrayList' cannot be of type 'List<MyJsEnum[]>'.
          <U extends List<Main.MyJsEnum[]>> void boundedMethod() {}
        > Error: Bound of type parameter 'U' of 'void BoundedByJsEnumArrayList.boundedMethod()' cannot be of type 'List<MyJsEnum[]>'.
        }
        class BaseWithTArrayParams<T>{
          void acceptsTVarargs(T... p) {}
          void acceptsTArray(T[] p) {}
          void acceptsTArrayArray(T[][] p) {}
          void acceptsTArrayList(List<T[]> p) {}
          void acceptsTArrayListArray(List<T[]>[] p) {}
          T[] returnsTArray() { return null; }
          T[][] returnsTArrayArray() { return null; }
          List<T[]> returnsTArrayList() { return null; }
          List<T[]>[] returnsTArrayListArray() { return null; }
        }
        class DerivedWithJsEnumArrayParams extends BaseWithTArrayParams<Main.MyJsEnum> {
          @Override void acceptsTVarargs(Main.MyJsEnum... p) {}
        > Error: Method 'void DerivedWithJsEnumArrayParams.acceptsTVarargs(MyJsEnum...)' cannot override method 'void BaseWithTArrayParams.acceptsTVarargs(Object...)' with a JsEnum array parameter.
          @Override void acceptsTArray(Main.MyJsEnum[] p) {}
        > Error: Method 'void DerivedWithJsEnumArrayParams.acceptsTArray(MyJsEnum[])' cannot override method 'void BaseWithTArrayParams.acceptsTArray(Object[])' with a JsEnum array parameter.
          @Override void acceptsTArrayArray(Main.MyJsEnum[][] p) {}
        > Error: Method 'void DerivedWithJsEnumArrayParams.acceptsTArrayArray(MyJsEnum[][])' cannot override method 'void BaseWithTArrayParams.acceptsTArrayArray(Object[][])' with a JsEnum array parameter.
          @Override void acceptsTArrayList(List<Main.MyJsEnum[]> p) {}
        > Error: Parameter 'p' in 'void DerivedWithJsEnumArrayParams.acceptsTArrayList(List<MyJsEnum[]> p)' cannot be of type 'List<MyJsEnum[]>'.
          @Override void acceptsTArrayListArray(List<Main.MyJsEnum[]>[] p) {}
        > Error: Parameter 'p' in 'void DerivedWithJsEnumArrayParams.acceptsTArrayListArray(List<MyJsEnum[]>[] p)' cannot be of type 'List<MyJsEnum[]>[]'.
          @Override Main.MyJsEnum[] returnsTArray() { return null; }
        > Error: Method 'MyJsEnum[] DerivedWithJsEnumArrayParams.returnsTArray()' cannot override method 'T[] BaseWithTArrayParams.returnsTArray()' with a JsEnum array return type.
          @Override Main.MyJsEnum[][] returnsTArrayArray() { return null; }
        > Error: Method 'MyJsEnum[][] DerivedWithJsEnumArrayParams.returnsTArrayArray()' cannot override method 'T[][] BaseWithTArrayParams.returnsTArrayArray()' with a JsEnum array return type.
          @Override List<Main.MyJsEnum[]> returnsTArrayList() { return null; }
        > Error: Return type of 'List<MyJsEnum[]> DerivedWithJsEnumArrayParams.returnsTArrayList()' cannot be of type 'List<MyJsEnum[]>'.
          @Override List<Main.MyJsEnum[]>[] returnsTArrayListArray() { return null; }
        > Error: Return type of 'List<MyJsEnum[]>[] DerivedWithJsEnumArrayParams.returnsTArrayListArray()' cannot be of type 'List<MyJsEnum[]>[]'.
        }
        class DerivedCallingSuperJsEnumVararg extends BaseWithTArrayParams<Main.MyJsEnum> {
          void callsSuperAcceptsTVarargs(Main.MyJsEnum... p) {
            super.acceptsTVarargs(p);
          > Error: JsEnum array 'MyJsEnum[]' cannot be assigned to 'T[]'.
          }
        }
        class BaseWithTArrayField<T>{
          T[] arr;
        }
        class DerivedWithJsEnumArrayField extends BaseWithTArrayField<Main.MyJsEnum> {}
        interface ObjectArrayGetter {
          Object[] get();
        }
        interface GenericArrayGetter<T> {
          T[] get();
        }
        interface CombinedGenericArrayGetter<T>
            extends ObjectArrayGetter, GenericArrayGetter<T> {}
        interface SubCombinedGenericArrayGetter
        > Error: Method 'MyJsEnum[] GenericArrayGetter.get()' cannot override method 'Object[] ObjectArrayGetter.get()' with a JsEnum array return type.
            extends CombinedGenericArrayGetter<Main.MyJsEnum> {}
        class BaseReturningJsEnumArray {
          public Main.MyJsEnum[] get() { return null; }
        }
        class AccidentalJsEnumArrayGetter
        > Error: Method 'MyJsEnum[] BaseReturningJsEnumArray.get()' cannot override method 'Object[] ObjectArrayGetter.get()' with a JsEnum array return type.
            extends BaseReturningJsEnumArray implements ObjectArrayGetter {}
        interface JsEnumArrayGetter {
          Main.MyJsEnum[] get();
        }
        interface CombinedArrayGetter extends ObjectArrayGetter, JsEnumArrayGetter {}
        > Error: Method 'MyJsEnum[] JsEnumArrayGetter.get()' cannot override method 'Object[] ObjectArrayGetter.get()' with a JsEnum array return type.
        interface CombinedArrayGetterReversed extends JsEnumArrayGetter, ObjectArrayGetter {}
        > Error: Method 'MyJsEnum[] JsEnumArrayGetter.get()' cannot override method 'Object[] ObjectArrayGetter.get()' with a JsEnum array return type.
        class GenericArrayBase<T> {
          public T[] get() { return null; }
        }
        class AccidentalGenericAsJsEnumArrayGetter
        > Error: Method 'MyJsEnum[] GenericArrayBase.get()' cannot override method 'MyJsEnum[] JsEnumArrayGetter.get()' with a JsEnum array return type.
            extends GenericArrayBase<Main.MyJsEnum> implements JsEnumArrayGetter {}
        interface JsEnumArrayConsumer {
          void accept(Main.MyJsEnum[] p);
        }
        interface GenericArrayConsumer<T> {
          void accept(T[] p);
        }
        interface CombinedArrayConsumer
        > Error: Method 'void JsEnumArrayConsumer.accept(MyJsEnum[])' cannot override method 'void GenericArrayConsumer.accept(Object[])' with a JsEnum array parameter.
            extends GenericArrayConsumer<Main.MyJsEnum>, JsEnumArrayConsumer {}
        class PublicGenericArrayBase<T> {
          public void accept(T[] p) {}
        }
        class AccidentalJsEnumArrayConsumer
        > Error: Method 'void PublicGenericArrayBase.accept(MyJsEnum[])' cannot override method 'void JsEnumArrayConsumer.accept(MyJsEnum[])' with a JsEnum array parameter.
            extends PublicGenericArrayBase<Main.MyJsEnum> implements JsEnumArrayConsumer {}
        """);
  }

  public void testJsEnumArrayInstanceofAndMemberAccessFails() {
    assertWithInlineMessages(
        "Main",
        """
        import jsinterop.annotations.*;
        public class Main {
          @JsEnum enum MyJsEnum {A, B}
          private static void tests(Object o) {
            if (o instanceof MyJsEnum[]) { }
        > Error: Cannot do instanceof against JsEnum array 'MyJsEnum[]'.
            MyJsEnum[] arr = new MyJsEnum[0];
            arr.getClass();
        > Error: Cannot access member of 'Object' with JsEnum array 'MyJsEnum[]'.
          }
        }
        """);
  }

  public void testJsEnumArrayInstanceofPatternFails() {
    assertWithInlineMessages(
        "Main",
        """
        import jsinterop.annotations.*;
        public class Main {
          @JsEnum enum MyJsEnum {A, B}
          record ArrayBox(MyJsEnum[] arr) {}
        > Error: JsEnum array 'MyJsEnum[]' cannot be assigned to 'Object[]'.
          private static void tests(Object o, ArrayBox ab) {
            if (o instanceof MyJsEnum[] arr) { }
        > Error: Cannot pattern match against JsEnum array 'MyJsEnum[]'.
            if (ab instanceof ArrayBox(Object[] objects)) { }
        > Error: JsEnum array 'MyJsEnum[]' cannot be pattern matched against 'Object[]'.
            if (ab instanceof ArrayBox(Object object)) { }
        > Error: JsEnum array 'MyJsEnum[]' cannot be pattern matched against 'Object'.
          }
        }
        """);
  }

  public void testJsEnumArrayRecordPatternSpecializationFails() {
    assertWithInlineMessages(
        "Main",
        """
        import jsinterop.annotations.*;
        public class Main {
          @JsEnum enum MyJsEnum {A, B}
          record Box<T>(T value) {}
          private static void tests(Box<MyJsEnum[]> b) {
        > Error: Parameter 'b' in 'void Main.tests(Box<MyJsEnum[]> b)' cannot be of type 'Box<MyJsEnum[]>'.
            if (b instanceof Box(_)) { }
        > Error: Record pattern cannot be of type 'Box<MyJsEnum[]>'.
          }
        }
        """);
  }

  public void testJsEnumArraySwitchPatternFails() {
    assertWithInlineMessages(
        "Main",
        """
        import jsinterop.annotations.*;
        public class Main {
          @JsEnum enum MyJsEnum {A, B}
          record ArrayBox(MyJsEnum[] arr) {}
        > Error: JsEnum array 'MyJsEnum[]' cannot be assigned to 'Object[]'.
          private static void tests(Object o, ArrayBox ab, MyJsEnum[] arr) {
            switch (ab) {
              case ArrayBox(Object[] objects) -> { }
        > Error: JsEnum array 'MyJsEnum[]' cannot be pattern matched against 'Object[]'.
            }
            switch (o) {
              case ArrayBox(Object object) -> { }
        > Error: JsEnum array 'MyJsEnum[]' cannot be pattern matched against 'Object'.
              default -> { }
            }
            switch (arr) {
              case Object[] objects -> { }
        > Error: JsEnum array 'MyJsEnum[]' cannot be pattern matched against 'Object[]'.
            }
          }
        }
        """);
  }

  public void testNativeJsEnumArraysSucceeds() {
    assertTranspileSucceeds(
            "test.Main",
            """
            import java.util.List;
            import java.util.function.Function;
            import jsinterop.annotations.*;
            public class Main {
              @JsEnum enum MyJsEnum {A, B}
              @JsEnum(isNative = true) enum NativeEnum {A, B}
              private static void arrays() {
                Object[] array = null;
                array[0] = MyJsEnum.A;
                List<MyJsEnum> l = null;
                Object[] oarr = l.toArray();
                Object o = new NativeEnum[1];
                NativeEnum[] arr = null;
                Comparable<?>[] ca = arr;
                List<NativeEnum[]> list = null;
                o = (Function<? extends Object, ? extends Object>) (NativeEnum[] p1) -> p1;
                o = (Function<? extends Object, ? extends Object>) (NativeEnum... p2) -> p2;
                o = (NativeEnum[]) o;
                if (o instanceof NativeEnum[]) { }
              }
            }
            """)
        .assertNoWarnings();
  }

  public void testJsEnumCovariantArrayAssignmentFails() {
    assertWithInlineMessages(
        "test.Main",
        """
        import java.util.*;
        import java.util.function.*;
        import jsinterop.annotations.*;
        public class Main {
          @JsEnum enum MyJsEnum { A, B }
          @JsEnum(hasCustomValue = true)
          enum CustomJsEnum {
            A(1);
            int value;
            CustomJsEnum(int value) { this.value = value; }
          }
          @JsEnum(isNative = true) enum NativeEnum { A, B }
          interface EnumArrayGetter {
            Enum<?>[] get();
          }
          static class NativeEnumArrayGetter implements EnumArrayGetter {
            @Override
            public NativeEnum[] get() { return null; }
        > Error: Method 'NativeEnum[] NativeEnumArrayGetter.get()' cannot override method 'Enum<?>[] EnumArrayGetter.get()' with a JsEnum return type.
          }
          private static void acceptsEnumVarargs(Enum<?>... es) {}
          static class EnumVarargsBox {
            EnumVarargsBox(Enum<?>... es) {}
          }
          private static void tests(
              NativeEnum[] nativeArr,
              NativeEnum[][] nativeArr2d,
              List<NativeEnum[]> nativeArrList,
              List<? extends NativeEnum[]> wildcardNativeArrList,
              List<MyJsEnum>[] jsEnumListArr,
              List<CustomJsEnum>[] customJsEnumListArr,
              Comparator<Enum<?>>[] byOrdinalArr) {
            Enum<?>[] ea1 = nativeArr;
        > Error: 'NativeEnum[]' cannot be assigned to 'Enum<?>[]'.
            Object o = (Enum<?>[]) nativeArr;
        > Error: 'NativeEnum[]' cannot be cast to 'Enum<?>[]'.
            Enum<?>[][] ea2d = nativeArr2d;
        > Error: 'NativeEnum[][]' cannot be assigned to 'Enum<?>[][]'.
            Enum<?>[] ea2 = wildcardNativeArrList.get(0);
        > Error: '<captured wildcard>' cannot be assigned to 'Enum<?>[]'.
            List<? extends Enum<?>[]> enumArrList = nativeArrList;
        > Error: 'List<NativeEnum[]>' cannot be assigned to 'List<?>'.
            List<? extends Enum<?>>[] ela = jsEnumListArr;
        > Error: 'List<MyJsEnum>[]' cannot be assigned to 'List<?>[]'.
            List<? extends Comparable<?>>[] cla = customJsEnumListArr;
        > Error: 'List<CustomJsEnum>[]' cannot be assigned to 'List<?>[]'.
            Comparator<? super MyJsEnum>[] compArr = byOrdinalArr;
        > Error: 'Comparator<Enum<?>>[]' cannot be assigned to 'Comparator<?>[]'.
            acceptsEnumVarargs(nativeArr);
        > Error: 'NativeEnum[]' cannot be assigned to 'Enum<?>[]'.
            acceptsEnumVarargs(NativeEnum.A);
        > Error: JsEnum 'NativeEnum' cannot be assigned to 'Enum<?>'.
            acceptsEnumVarargs(NativeEnum.A, NativeEnum.B);
        > Error: JsEnum 'NativeEnum' cannot be assigned to 'Enum<?>'.
            new EnumVarargsBox(nativeArr);
        > Error: 'NativeEnum[]' cannot be assigned to 'Enum<?>[]'.
            Consumer<NativeEnum[]> enumVarargsRef = Main::acceptsEnumVarargs;
        > Error: 'NativeEnum[]' cannot be assigned to 'Enum<?>[]'.
            Function<NativeEnum[], EnumVarargsBox> enumVarargsCtorRef = EnumVarargsBox::new;
        > Error: 'NativeEnum[]' cannot be assigned to 'Enum<?>[]'.
          }
        }
        """);
  }

  public void testJsEnumSwitchStatementSucceeds() {
    assertTranspileSucceeds(
            "test.Main",
            """
            import jsinterop.annotations.*;
            public class Main {
              @JsEnum enum NonNativeEnum { A, B }
              @JsEnum(isNative = true) enum NativeEnum { A, B }
              public static void test(NonNativeEnum nonNativeEnum, NativeEnum nativeEnum) {
                switch (nonNativeEnum) {
                  case A:
                  case B:
                    break;
                }
                switch (nonNativeEnum) {
                  case A:
                    break;
                }
                switch (nonNativeEnum) {
                  default:
                    break;
                }
                switch (nativeEnum) {
                  case A:
                  case B:
                    break;
                  default:
                }
                switch (nativeEnum) {
                  case A:
                    break;
                  default:
                }
              }
            }
            """)
        .assertNoWarnings();
  }

  public void testJsEnumSwitchStatementFails() {
    assertWithInlineMessages(
        "test.Main",
        """
        import jsinterop.annotations.*;
        public class Main {
          @JsEnum(isNative = true) enum NativeEnum { A, B }
          public static void test(NativeEnum nativeEnum) {
            switch (nativeEnum) {
        > Error: Switch on native JsEnum 'NativeEnum' should have an explicit default branch. Add a default branch like:
        >   default: // Present for potential version skew with native JsEnums.
        >     ...
              case A:
              case B:
                break;
            }
            switch (nativeEnum) {
        > Error: Switch on native JsEnum 'NativeEnum' should have an explicit default branch. Add a default branch like:
        >   default: // Present for potential version skew with native JsEnums.
        >     ...
              case A:
                break;
            }
            switch (getNativeEnum()) {
        > Error: Switch on native JsEnum 'NativeEnum' should have an explicit default branch. Add a default branch like:
        >   default: // Present for potential version skew with native JsEnums.
        >     ...
              case A:
              case B:
                break;
            }
            switch (getTemplatedNativeEnum()) {
        > Error: Switch on native JsEnum 'NativeEnum' should have an explicit default branch. Add a default branch like:
        >   default: // Present for potential version skew with native JsEnums.
        >     ...
              case A:
              case B:
                break;
            }
          }
          public static NativeEnum getNativeEnum() {
            return NativeEnum.A;
          }
          public static <T extends NativeEnum> T getTemplatedNativeEnum() {
            return (T) NativeEnum.A;
          }
        }
        """);
  }

  public void testJsEnumSwitchExpressionSucceeds() {
    assertTranspileSucceeds(
            "test.Main",
            """
            import jsinterop.annotations.*;
            public class Main {
              @JsEnum enum NonNativeEnum { A, B }
              @JsEnum(isNative = true) enum NativeEnum { A, B }
              public static void test(NonNativeEnum nonNativeEnum, NativeEnum nativeEnum) {
                boolean b;
                b = switch (nonNativeEnum) {
                  case A, B -> true;
                };
                b = switch (nonNativeEnum) {
                  case A -> true;
                  default -> false;
                };
                b = switch (nonNativeEnum) {
                  default -> false;
                };
                b = switch (nativeEnum) {
                  case A, B -> true;
                  default -> false;
                };
                b = switch (nativeEnum) {
                  case A -> true;
                  default -> false;
                };
              }
            }
            """)
        .assertNoWarnings();
  }

  public void testJsEnumSwitchExpressionFails() {
    assertWithInlineMessages(
        "test.Main",
        """
        import jsinterop.annotations.*;
        public class Main {
          @JsEnum(isNative = true) enum NativeEnum { A, B }
          public static void test(NativeEnum nativeEnum) {
            boolean b;
            b = switch (nativeEnum) {
        > Error: Switch on native JsEnum 'NativeEnum' should have an explicit default branch. Add a default branch like:
        >   // Present for potential version skew with native JsEnums.
        >   default -> ...
              case A, B -> true;
            };
            b = switch (getNativeEnum()) {
        > Error: Switch on native JsEnum 'NativeEnum' should have an explicit default branch. Add a default branch like:
        >   // Present for potential version skew with native JsEnums.
        >   default -> ...
              case A, B -> true;
            };
            b = switch (getTemplatedNativeEnum()) {
        > Error: Switch on native JsEnum 'NativeEnum' should have an explicit default branch. Add a default branch like:
        >   // Present for potential version skew with native JsEnums.
        >   default -> ...
              case A, B -> true;
            };
          }
          public static NativeEnum getNativeEnum() {
            return NativeEnum.A;
          }
          public static <T extends NativeEnum> T getTemplatedNativeEnum() {
            return (T) NativeEnum.A;
          }
        }
        """);
  }

  public void testInnerNativeJsTypeFails() {
    assertWithInlineMessages(
        "EntryPoint",
        """
        import jsinterop.annotations.*;
        public class EntryPoint {
          @JsType(isNative = true)
          public class Buggy {}
        > Error: Non static inner class 'Buggy' cannot be a native JsType.
        }
        """);
  }

  public void testInnerJsTypeSucceeds() {
    assertTranspileSucceeds(
            "EntryPoint",
            """
            import jsinterop.annotations.*;
            public class EntryPoint {
              @JsType
              public static class Buggy {}
            }
            """)
        .assertNoWarnings();
  }

  public void testLocalJsTypeFails() {
    assertWithInlineMessages(
        "test.Buggy",
        """
        import jsinterop.annotations.*;
        public class Buggy {
          void m() {
            @JsType
            class Local {}
        > Error: Local class 'Local' cannot be a JsType.
          }
        }
        """);
  }

  public void testRecordJsTypeSucceeds() {
    assertWithInlineMessages(
        "test.Buggy",
        """
        import jsinterop.annotations.*;
        @JsType
        public record Buggy() {}
        """);
  }

  public void testRecordNativeJsTypeFails() {
    assertWithInlineMessages(
        "test.Buggy",
        """
        import jsinterop.annotations.*;
        @JsType(isNative = true)
        record NativeBuggy() {}
        > Error: Record class 'NativeBuggy' cannot be a native JsType.
        """);
  }

  public void testJsInteropAnnotationsOnRecordAccessorFails() {
    assertWithInlineMessages(
        "test.Buggy",
        """
        import jsinterop.annotations.*;
        @JsType
        public record Buggy(int x, int y, int z) {
          @JsMethod
          public int x() { return x; }
        > Error: Record component 'int Buggy.x()' cannot be a JsMethod.
          @JsProperty
          public int y() { return y; }
        > Error: Record component accessor 'int Buggy.y()' should declare its JsInterop annotations on the component.
          // TODO(b/271602011): We should disallow this when we disallow other no-effect @JsIgnores.
          @JsIgnore
          public int z() { return z; }
        }
        """);
  }

  public void testJsOptionalOnRecordComponentFails() {
    assertWithInlineMessages(
        "test.Buggy",
        """
        import jsinterop.annotations.*;
        @JsType
        public record Buggy(@JsOptional String x) {
        > Error: Record component 'x' cannot be JsOptional.
        }
        //
        @JsType
        record BuggyWithExplicitCanonicalConstructor(@JsOptional String x) {
          // TODO(b/508710887): Disallow @JsOptional on components even when the canonical
          // constructor is explicitly defined.
          public BuggyWithExplicitCanonicalConstructor(String x) {
            this.x = x;
          }
        }
        """);
  }

  public void testJsMethodOnRecordComponentFails() {
    assertWithInlineMessages(
        "test.Buggy",
        """
        import jsinterop.annotations.*;
        public record Buggy(@JsMethod String x, @JsMethod String y) {
        > Error: Record component 'String Buggy.x()' cannot be a JsMethod.
          // TODO(b/508710887): Disallow @JsMethod on components with custom accessors.
          public String y() { return y; }
        }
        """);
  }

  public void testJsInteropAnnotationsRecordMethodSucceeds() {
    assertWithInlineMessages(
        "test.Buggy",
        """
        import jsinterop.annotations.*;
        @JsType
        public record Buggy() {
          @JsMethod
          public void foo(@JsOptional Double x) {}
        }
        """);
  }

  public void testJsConstructorsInRecordSucceeds() {
    assertTranspileSucceeds(
            "test.Buggy",
            """
            import jsinterop.annotations.*;

            record CompactJsConstructor(int x, int y) {
              @JsConstructor
              CompactJsConstructor {}
            }
            @JsType
            record IgnoredConstructor(int x, int y) {
              @JsConstructor
              IgnoredConstructor(int x, int y) {
                this.x = x;
                this.y = y;
              }
              @JsIgnore
              public IgnoredConstructor(int x) {
                this(x, 0);
              }
            }
            """)
        .assertNoWarnings();
  }

  public void testMultipleJsConstructorsInRecordFails() {
    assertWithInlineMessages(
        "test.BuggyFails",
        """
        import jsinterop.annotations.*;
        @JsType
        public record BuggyFails(int x, int y) {
        > Error: More than one JsConstructor exists for 'BuggyFails'.
          // TODO(goktug): We should not complain about "component" in non-canonical constructor.
          public BuggyFails(@JsOptional int x) {
          > Error: Record component 'x' cannot be JsOptional.
            this(x, 0);
          }
        }
        """);
  }

  public void testCollidingMembersInRecordFails() {
    assertWithInlineMessages(
        "test.Buggy",
        """
        import jsinterop.annotations.*;

        @JsType
        record Buggy(int x, @JsProperty(name = "y") int foo) {
        > Error: 'int Buggy.foo()' and 'void Buggy.y(int)' cannot both use the same JavaScript name 'y'.
        > Error: 'int Buggy.x()' and 'void Buggy.x(int)' cannot both use the same JavaScript name 'x'.

          public void x(int i) {}
          public void y(int i) {}
        }

        @JsType
        record BuggyParent(int x) implements Foo {
        > Error: JsProperty 'int BuggyParent.x()' cannot override JsMethod 'int Foo.x()'.
        }

        interface Foo {
          @JsMethod
          int x();
        }
        """);
  }

  public void testNonCollidingInheritedMembersInRecordSucceeds() {
    assertTranspileSucceeds(
            "test.Buggy",
            """
            import jsinterop.annotations.*;
            @JsType
            public record Buggy(int x) implements Bar {}
            interface Bar {
              @JsProperty(name = "x")
              int x();
            }
            """)
        .assertNoWarnings();
  }

  public void testNativeJsTypeImplementsNativeJsTypeSucceeds() {
    newTesterWithDefaults()
        .addCompilationUnit(
            "test.Buggy",
            """
            import jsinterop.annotations.*;
            @JsType(isNative = true)
            public class Buggy implements Super {}
            """)
        .addCompilationUnit(
            "test.Super",
            """
            import jsinterop.annotations.*;
            @JsType(isNative = true)
            public interface Super {}
            """)
        .assertTranspileSucceeds()
        .assertNoWarnings();
  }

  public void testNativeJsTypeInterfaceImplementsNativeJsTypeSucceeds() {
    newTesterWithDefaults()
        .addCompilationUnit(
            "test.Buggy",
            """
            import jsinterop.annotations.*;
            @JsType(isNative = true)
            public interface Buggy extends Super {}
            """)
        .addCompilationUnit(
            "test.Super",
            """
            import jsinterop.annotations.*;
            @JsType(isNative = true)
            public interface Super {}
            """)
        .assertTranspileSucceeds()
        .assertNoWarnings();
  }

  public void testNativeJsTypeExtendsJsTypeFails() {
    assertWithInlineMessages(
        "test.Buggy",
        """
        import jsinterop.annotations.*;
        @JsType(isNative = true)
        public class Buggy extends Super {}
        > Error: Native JsType 'Buggy' can only extend native JsType classes.
        """,
        "test.Super",
        """
        import jsinterop.annotations.*;
        @JsType
        public class Super {}
        """);
  }

  public void testNativeJsTypeImplementsJsTypeInterfaceFails() {
    assertWithInlineMessages(
        "test.Buggy",
        """
        import jsinterop.annotations.*;
        @JsType(isNative = true)
        public class Buggy implements Interface {}
        > Error: Native JsType 'Buggy' can only implement native JsType interfaces.
        """,
        "test.Interface",
        """
        import jsinterop.annotations.*;
        @JsType
        public interface Interface {}
        """);
  }

  public void testNativeJsTypeInterfaceExtendsJsTypeInterfaceFails() {
    assertWithInlineMessages(
        "test.Buggy",
        """
        import jsinterop.annotations.*;
        @JsType(isNative = true)
        public interface Buggy extends Interface {}
        > Error: Native JsType 'Buggy' can only extend native JsType interfaces.
        """,
        "test.Interface",
        """
        import jsinterop.annotations.*;
        @JsType
        public interface Interface {}
        """);
  }

  public void testNativeJsTypeImplementsNonJsTypeFails() {
    assertWithInlineMessages(
        "test.Buggy",
        """
        import jsinterop.annotations.*;
        @JsType(isNative = true)
        public class Buggy implements Interface {}
        > Error: Native JsType 'Buggy' can only implement native JsType interfaces.
        """,
        "test.Interface",
        "public interface Interface {}");
  }

  public void testNativeJsTypeInterfaceExtendsNonJsTypeFails() {
    assertWithInlineMessages(
        "test.Buggy",
        """
        import jsinterop.annotations.*;
        @JsType(isNative = true)
        public interface Buggy extends Super {}
        > Error: Native JsType 'Buggy' can only extend native JsType interfaces.
        """,
        "test.Super",
        "public interface Super {}");
  }

  public void testNativeJsTypeInterfaceNonAbstractMethodsFails() {
    assertWithInlineMessages(
        "test.Buggy",
        """
        import jsinterop.annotations.*;
        @JsType(isNative=true) interface Interface {
          @JsOverlay default void someOtherMethod() {}
        }
        class OtherClass implements Interface {
          public void someOtherMethod() {}
        > Error: Method 'void OtherClass.someOtherMethod()' cannot override a JsOverlay method 'void Interface.someOtherMethod()'.
        }
        @JsType(isNative=true) public interface Buggy extends Interface {
          default void someMethod() {}
        > Error: Native JsType method 'void Buggy.someMethod()' should be native, abstract or JsOverlay.
          private void somePrivateMethod() {}
        > Error: Native JsType method 'void Buggy.somePrivateMethod()' should be native, abstract or JsOverlay.
          static void someStaticMethod() {}
        > Error: Native JsType method 'void Buggy.someStaticMethod()' should be native, abstract or JsOverlay.
          void someOtherMethod();
        > Error: Method 'void Buggy.someOtherMethod()' cannot override a JsOverlay method 'void Interface.someOtherMethod()'.
        }
        """);
  }

  public void testSealedClassExtendingNativeJsTypeSucceeds() {
    assertTranspileSucceeds(
            "test.Buggy",
            """
            import jsinterop.annotations.*;
            @JsType(isNative=true)
            class NativeBase {}
            sealed class SealedClass extends NativeBase { @JsConstructor SealedClass() {} }
            final class Subtype extends SealedClass { @JsConstructor Subtype() {} }
            """)
        .assertNoWarnings();
  }

  public void testNativeJsTypeSealedTypeFails() {
    assertWithInlineMessages(
        "test.Foo",
        """
        import jsinterop.annotations.*;
        @JsType(isNative = true)
        sealed class SealedNativeClass {}
        > Error: Sealed class 'SealedNativeClass' cannot be a native JsType.
        @JsType(isNative = true)
        sealed interface SealedNativeInterface {}
        > Error: Sealed interface 'SealedNativeInterface' cannot be a native JsType.
        @JsType(isNative = true)
        final class NativeSubtype extends SealedNativeClass implements SealedNativeInterface { @JsConstructor NativeSubtype() {} }
        > Error: Native JsType 'NativeSubtype' cannot implement sealed interface 'SealedNativeInterface'.
        > Error: Native JsType 'NativeSubtype' cannot extend sealed class 'SealedNativeClass'.
        @JsType(isNative = true)
        sealed class SealedNativeSubtype extends SealedNativeClass implements SealedNativeInterface {}
        > Error: Sealed class 'SealedNativeSubtype' cannot be a native JsType.
        > Error: Native JsType 'SealedNativeSubtype' cannot implement sealed interface 'SealedNativeInterface'.
        > Error: Native JsType 'SealedNativeSubtype' cannot extend sealed class 'SealedNativeClass'.
        final class FinalSubtype extends SealedNativeSubtype { @JsConstructor FinalSubtype() {} }
        """);
  }

  public void testJsOptionalSucceeds() {
    newTesterWithDefaults()
        .addCompilationUnit(
            "org.jspecify.annotations.Nullable",
            """
            @java.lang.annotation.Target(java.lang.annotation.ElementType.TYPE_USE)
            public @interface Nullable {}
            """)
        .addCompilationUnit(
            "test.Buggy",
            """
            import jsinterop.annotations.*;
            import org.jspecify.annotations.*;
            public class Buggy<T> {
              @JsConstructor public Buggy(@JsOptional Object a) {}
              @JsMethod public void foo(int a, Object b, @JsOptional String c) {}
              @JsMethod public void bar(int a, @JsOptional Object b, @JsOptional String c) {}
              @JsMethod public void baz(@JsOptional String a, @JsOptional Object b) {}
              @JsMethod public void qux(@JsOptional String c, Object... os) {}
              @JsMethod public void corge(int a, @JsOptional @Nullable T b, Object... c) {}
            }
            class SubBuggy extends Buggy<String> {
              @JsConstructor
              public SubBuggy() { super(null); }
              @JsMethod public void corge(int a, @JsOptional String b, Object... c) {}
            }
            @JsFunction interface Function {
              void m(String a, @JsOptional String b);
            }
            final class FunctionImpl implements Function {
               public void m(String a, @JsOptional String b) {}
            }
            class Main {
              public static void main() {
                Object o;
                o = (Function) (String s, @JsOptional String b) -> {};
              }
            }
            """)
        .assertTranspileSucceeds()
        .assertNoWarnings();
  }

  public void testJsOptionalNotJsOptionalOverrideFails() {
    assertWithInlineMessages(
        "org.jspecify.annotations.Nullable",
        """
        @java.lang.annotation.Target(java.lang.annotation.ElementType.TYPE_USE)
        public @interface Nullable {}
        """,
        "test.Buggy",
        """
        import jsinterop.annotations.*;
        import org.jspecify.annotations.*;
        interface Interface {
          @JsMethod void foo(@JsOptional Object o);
          @JsMethod Object bar(@JsOptional Object o);
        }
        public class Buggy implements Interface {
          @Override
          @JsMethod public void foo(Object o) {}
          > Error: Method 'void Buggy.foo(Object o)' should declare parameter 'o' as JsOptional.
          @Override
          @JsMethod public String bar(Object o) { return null; }
        > Error: Method 'String Buggy.bar(Object o)' should declare parameter 'o' as JsOptional.
        }
        interface I<T> {
          @JsMethod void m(@JsOptional @Nullable T t);
        }
        class Implementor implements I<Integer> {
          public void m(Integer i) {}
        > Error: Method 'void Implementor.m(Integer i)' should declare parameter 'i' as JsOptional.
        }
        @JsFunction interface Function {
          void m(String a, @JsOptional String b);
        }
        class Main {
          public static void main() {
            Object o;
            // TODO(b/72319249): This should not pass restriction checks.
            o = (Function) (String s, String b) -> {};
          }
        }
        """);
  }

  public void testJsOptionalNotAtEndFails() {
    assertWithInlineMessages(
        "test.Buggy",
        """
        import jsinterop.annotations.*;
        public class Buggy {
           @JsConstructor
           public Buggy(@JsOptional String a, Object b, @JsOptional String c) {}
        > Error: JsOptional parameter 'a' in method 'Buggy(String a, Object b, String c)' cannot precede parameters that are not JsOptional.
           @JsMethod
           public void bar(int a, @JsOptional Object b, String c) {}
        > Error: JsOptional parameter 'b' in method 'void Buggy.bar(int a, Object b, String c)' cannot precede parameters that are not JsOptional.
           @JsMethod
           public void baz(@JsOptional Object a, String b, Object... c) {}
        > Error: JsOptional parameter 'a' in method 'void Buggy.baz(Object a, String b, Object... c)' cannot precede parameters that are not JsOptional.
        }
        """);
  }

  public void testJsOptionalOnInvalidParametersFails() {
    assertWithInlineMessages(
        "test.Buggy",
        """
        import jsinterop.annotations.*;
        public class Buggy {
           @JsConstructor public Buggy(@JsOptional int a) {}
        > Error: JsOptional parameter 'a' in method 'Buggy(int a)' cannot be of a primitive type.
           @JsMethod public void bar(int a, @JsOptional Object b, @JsOptional String... c) {}
        > Error: JsOptional parameter 'c' in method 'void Buggy.bar(int a, Object b, String... c)' cannot be a varargs parameter.
        }
        """);
  }

  public void testJsOptionalOnNonNullableParameterFails() {
    assertWithInlineMessages(
        "test.Buggy",
        """
        import jsinterop.annotations.*;
        public class Buggy {
           @JsMethod public <T> void bar(@JsOptional @JsNonNull T a, @JsOptional @JsNonNull String b) {}
           > Error: JsOptional parameter 'b' in method 'void Buggy.bar(T a, String b)' has to be nullable.
           > Error: JsOptional parameter 'a' in method 'void Buggy.bar(T a, String b)' has to be nullable.
        }
        """);
  }

  public void testJsOptionalOnNullableTypeVariableParameterSucceeds() {
    newTesterWithDefaults()
        .addArgs(
            "-experimentalenablejspecifysupportdonotenablewithoutjspecifystaticcheckingoryoumightcauseanoutage")
        .addCompilationUnit(
            "org.jspecify.annotations.NullMarked", "public @interface NullMarked {}")
        .addCompilationUnit(
            "org.jspecify.annotations.Nullable",
            """
            @java.lang.annotation.Target(java.lang.annotation.ElementType.TYPE_USE)
            public @interface Nullable {}
            """)
        .addCompilationUnit(
            "test.Buggy",
            """
            import jsinterop.annotations.*;
            import org.jspecify.annotations.*;
            @NullMarked
            public class Buggy {
               @JsMethod public <T extends @Nullable Object> void bar(@JsOptional @Nullable T a, @JsOptional @Nullable String b) {}
            }
            """)
        .assertTranspileSucceeds()
        .assertNoWarnings();
  }

  public void testJsOptionalOnNonJsExposedMethodsFails() {
    assertWithInlineMessages(
        "test.Buggy",
        """
        import jsinterop.annotations.*;
        public class Buggy {
          public void fun(int a, @JsOptional Object b, @JsOptional String c) {}
        > Error: JsOptional parameter in 'void Buggy.fun(int a, Object b, String c)' can only be declared in a JsMethod, a JsConstructor or a JsFunction.
          @JsProperty public void setBar(@JsOptional Object o) {}
        > Error: JsOptional parameter in 'void Buggy.setBar(Object o)' can only be declared in a JsMethod, a JsConstructor or a JsFunction.
        }
        @JsType(isNative = true) class Native {
          @JsOverlay public final void fun( @JsOptional Object a) {}
        > Error: JsOptional parameter in 'void Native.fun(Object a)' can only be declared in a JsMethod, a JsConstructor or a JsFunction.
        }
        """);
  }

  public void testJsOverlayOnNativeJsTypeInterfaceSucceeds() {
    assertTranspileSucceeds(
            "test.Buggy",
            """
            import jsinterop.annotations.*;
            @JsType(isNative = true)
            public interface Buggy {
              @JsOverlay Object obj = new Object();
              @JsOverlay default void someOverlayMethod() {};
              @JsOverlay private void somePrivateOverlayMethod() {};
              @JsOverlay static void someStaticOverlayMethod() {};
            }
            """)
        .assertNoWarnings();
  }

  public void testJsOverlayOnNativeJsTypeMemberSucceeds() {
    assertTranspileSucceeds(
            "test.Buggy",
            """
            import jsinterop.annotations.*;
            @JsType(isNative=true) final class FinalType {
              @JsOverlay public void n() { }
            }
            @JsType(isNative=true) interface NativeInterface {
              @JsOverlay public static Object object = new Object();
              @JsOverlay public static final Object other = new Object();
              @JsOverlay public Object another = new Object();
              @JsOverlay public final Object yetAnother = new Object();
            }
            @JsType(isNative=true) public class Buggy {
              @JsOverlay public static Object object = new Object();
              @JsOverlay public static final Object other = new Object();
              @JsOverlay public static void m() { }
              @JsOverlay public static void m(int x) { }
              @JsOverlay private static void m(boolean x) { }
              @JsOverlay private void m(String x) { }
              @JsOverlay public final void n() { }
              @JsOverlay public final void n(int x) { }
              @JsOverlay private final void n(boolean x) { }
              @JsOverlay final void o() { }
              @JsOverlay protected final void p() { }
            }
            """)
        .assertNoWarnings();
  }

  public void testJsOverlayWithSuperFails() {
    assertWithInlineMessages(
        "test.Buggy",
        """
        import jsinterop.annotations.*;
        @JsType(isNative=true) class SuperBuggy {
          public native void m();
        }
        @JsType(isNative=true) public class Buggy extends SuperBuggy {
          @JsOverlay public final void n() { super.m(); }
        > Error: Cannot use 'super' in JsOverlay method 'void Buggy.n()'.
        }
        """);
  }

  public void testJsOverlayImplementingInterfaceMethodFails() {
    assertWithInlineMessages(
        "test.Buggy",
        """
        import jsinterop.annotations.*;
        @JsType(isNative=true) interface IBuggy {
          void m();
          Object n();
        }
        @JsType(isNative=true) public class Buggy implements IBuggy {
          @JsOverlay public final void m() { }
        > Error: JsOverlay method 'void Buggy.m()' cannot override a supertype method.
          @JsOverlay public final String n() { return null; }
        > Error: JsOverlay method 'String Buggy.n()' cannot override a supertype method.
        }
        """);
  }

  public void testJsOverlayOverridingSuperclassMethodFails() {
    assertWithInlineMessages(
        "test.Buggy",
        """
        import jsinterop.annotations.*;
        @JsType(isNative=true) class Super {
          public native void m();
          public native Object n();
        }
        @JsType(isNative=true) public class Buggy extends Super {
          @JsOverlay public final void m() { }
        > Error: JsOverlay method 'void Buggy.m()' cannot override a supertype method.
          @JsOverlay public final String n() { return null; }
        > Error: JsOverlay method 'String Buggy.n()' cannot override a supertype method.
        }
        """);
  }

  public void testJsOverlayOnNonFinalMethodAndInstanceFieldFails() {
    assertWithInlineMessages(
        "test.Buggy",
        """
        import jsinterop.annotations.*;
        @JsType(isNative = true)
        public class Buggy {
          @JsOverlay public final int f2 = 2;
        > Error: JsOverlay field 'Buggy.f2' can only be static.
          @JsOverlay
          public void m() {}
        > Error: JsOverlay method 'void Buggy.m()' has to be final.
        }
        """);
  }

  public void testJsOverlayWithStaticInitializerSucceeds() {
    assertTranspileSucceeds(
            "test.Buggy",
            """
            import jsinterop.annotations.*;
            @JsType(isNative = true)
            public class Buggy {
              @JsOverlay public static final Object f1 = new Object();
              @JsOverlay public static int f2 = 2;
              static { f2 = 3; }
            }
            """)
        .assertNoWarnings();
  }

  public void testJsOverlayOnNonNativeJsTypeFails() {
    assertWithInlineMessages(
        "test.Buggy",
        """
        import jsinterop.annotations.*;
        @JsType
        public class Buggy {
          @JsOverlay public static final int F = 2;
        > Error: JsOverlay 'Buggy.F' can only be declared in a native type or @JsFunction interface.
          @JsOverlay
          public final void m() {};
        > Error: JsOverlay 'void Buggy.m()' can only be declared in a native type or @JsFunction interface.
        }
        """);
  }

  public void testJsTypeExtendsNativeJsTypeSucceeds() {
    assertTranspileSucceeds(
            "test.Buggy",
            """
            import jsinterop.annotations.*;
            @JsType(isNative=true) class Super {
            }
            @JsType public class Buggy extends Super {
            }
            """)
        .assertNoWarnings();
  }

  public void testJsTypeExtendsNonJsTypeSucceeds() {
    assertTranspileSucceeds(
            "test.Buggy",
            """
            import jsinterop.annotations.*;
            class Super {
            }
            @JsType public class Buggy extends Super {
            }
            """)
        .assertNoWarnings();
  }

  public void testJsTypeImplementsNativeJsTypeInterfaceSucceeds() {
    assertTranspileSucceeds(
            "test.Buggy",
            """
            import jsinterop.annotations.*;
            @JsType(isNative=true) interface Interface {
            }
            @JsType public class Buggy implements Interface {
            }
            """)
        .assertNoWarnings();
  }

  public void testJsTypeImplementsNonJsTypeInterfaceSucceeds() {
    assertTranspileSucceeds(
            "test.Buggy",
            """
            import jsinterop.annotations.*;
            interface Interface {
            }
            @JsType public class Buggy implements Interface {
            }
            """)
        .assertNoWarnings();
  }

  public void testJsTypeInterfaceExtendsNativeJsTypeInterfaceSucceeds() {
    assertTranspileSucceeds(
            "test.Buggy",
            """
            import jsinterop.annotations.*;
            @JsType(isNative=true) interface Interface {
            }
            @JsType public interface Buggy extends Interface {
            }
            """)
        .assertNoWarnings();
  }

  public void testJsTypeInterfaceExtendsNonJsTypeInterfaceSucceeds() {
    assertTranspileSucceeds(
            "test.Buggy",
            """
            import jsinterop.annotations.*;
            interface Interface {
            }
            @JsType public interface Buggy extends Interface {
            }
            """)
        .assertNoWarnings();
  }

  public void testNativeJsTypeExtendsNativeJsTypeSucceeds() {
    assertTranspileSucceeds(
            "test.Buggy",
            """
            import jsinterop.annotations.*;
            @JsType(isNative=true) class Super {
              public native int hashCode();
            }
            @JsType(isNative=true) interface HasHashCode {
              int hashCode();
            }
            @JsType(isNative=true) public class Buggy extends Super {
              public native String toString();
              public native boolean equals(Object obj);
            }
            @JsType(isNative=true) class OtherBuggy implements HasHashCode {
              public native String toString(int i);
              public native boolean equals(Object obj);
              public native int hashCode();
            }
            @JsType(isNative=true) class NativeType {}
            interface A { int hashCode(); }
            class SomeClass extends NativeType implements A {
              @JsConstructor public SomeClass () {}
              public int hashCode() { return 0; }
            }
            @JsType(isNative=true) interface NativeInterface {}
            class SomeClass3 implements NativeInterface {}
            """)
        .assertNoWarnings();
  }

  public void testNativeJsTypeBadMembersFails() {
    assertWithInlineMessages(
        "test.Buggy",
        """
        import jsinterop.annotations.*;
        @JsType(isNative=true) abstract class Buggy {
          public static final int s = 42;
        > Error: Native JsType field 'Buggy.s' cannot have initializer.
          public static int t = 42;
        > Error: Native JsType field 'Buggy.t' cannot have initializer.
          public final int f = 42;
        > Error: Native JsType field 'Buggy.f' cannot have initializer.
          public int g = 42;
        > Error: Native JsType field 'Buggy.g' cannot have initializer.
          public void o() {}
        > Error: Native JsType method 'void Buggy.o()' should be native, abstract or JsOverlay.
          public native void p() /*-{}-*/;
        }
        @JsType(isNative=true) class NativeType {}
        interface A { @JsMethod(name="something") int hashCode(); }
        > Error: 'int A.hashCode()' cannot be assigned JavaScript name 'something' that is different from the JavaScript name of a method it overrides ('int Object.hashCode()' with JavaScript name 'hashCode').
        class SomeClass extends NativeType implements A {
          @JsConstructor public SomeClass() {}
          public int hashCode() { return 0; }
        > Error: 'int SomeClass.hashCode()' cannot be assigned JavaScript name 'something' that is different from the JavaScript name of a method it overrides ('int Object.hashCode()' with JavaScript name 'hashCode').
        }
        @JsType(isNative=true) class NativeTypeWithHashCode {
          public native int hashCode();
        }
        class SomeClass3 extends NativeTypeWithHashCode implements A {
        > Error: 'int NativeTypeWithHashCode.hashCode()' cannot be assigned JavaScript name 'hashCode' (exposed by test.SomeClass3) that is different from the JavaScript name of a method it overrides ('int A.hashCode()' with JavaScript name 'something').
          @JsConstructor public SomeClass3() {}
        }
        @JsType(isNative=true) interface NativeInterface {
          public Object foo();
        }
        @JsType(isNative=true) class NativeTypeWithBridge implements NativeInterface {
          public String foo() { return null; }
        > Error: Native JsType method 'String NativeTypeWithBridge.foo()' should be native, abstract or JsOverlay.
        }
        """);
  }

  public void testNativeJsTypeImplementingJavaLangObjectMethodsSucceeds() {
    assertTranspileSucceeds(
            "test.NativeType",
            """
            import jsinterop.annotations.*;
            @JsType(isNative=true) class NativeType {}
            interface B { int hashCode(); }
            @JsType(isNative=true) class NativeTypeWithHashCode {
              public native int hashCode();
            }
            """)
        .assertNoWarnings();
  }

  public void testSubclassOfNativeJsTypeBadMembersFails() {
    assertWithInlineMessages(
        "test.Buggy",
        """
        import jsinterop.annotations.*;
        @JsType(isNative=true) class NativeType {
          @JsMethod(name ="string")
          public native String toString();
          > Error: 'String NativeType.toString()' cannot be assigned JavaScript name 'string' that is different from the JavaScript name of a method it overrides ('String Object.toString()' with JavaScript name 'toString').
          @JsOverlay
          public final String callToString() { return super.toString(); }
          > Error: Cannot use 'super' in JsOverlay method 'String NativeType.callToString()'.
        }
        class Buggy extends NativeType {
          @JsConstructor Buggy() {}
          public String toString() { return null; }
          > Error: 'String Buggy.toString()' cannot be assigned JavaScript name 'string' that is different from the JavaScript name of a method it overrides ('String Object.toString()' with JavaScript name 'toString').
          @JsMethod(name = "blah")
          public int hashCode() { return super.hashCode(); }
          > Error: 'int Buggy.hashCode()' cannot be assigned JavaScript name 'blah' that is different from the JavaScript name of a method it overrides ('int Object.hashCode()' with JavaScript name 'hashCode').
          > Error: Cannot use 'super' to call 'int Object.hashCode()' from a subclass of a native class.
        }
        class SubBuggy extends Buggy {
          @JsConstructor SubBuggy() {}
          public boolean equals(Object obj) { return super.equals(obj); }
          > Error: Cannot use 'super' to call 'boolean Object.equals(Object)' from a subclass of a native class.
          public Object foo(Object obj) { return null; }
        }
        class SubBuggy2 extends SubBuggy {
          @JsConstructor SubBuggy2() {}
          public String foo(Object obj) { return super.toString(); }
          > Error: Cannot use 'super' to call 'String Buggy.toString()' from a subclass of a native class.
        }
        """);
  }

  public void testSubclassOfNativeJsTypeNestedClassesCanUseSuper() {
    assertTranspileSucceeds(
            "test.Main",
            """
            import jsinterop.annotations.*;
            @JsType(isNative=true) class NativeType {}
            class Main extends NativeType {
              @JsConstructor Main() {}
              public Object m() {
                return new Object() {
                  public int hashCode() { return super.hashCode(); }
                };
              }
              public String n() {
                class Local {
                  public String toString() { return super.toString(); }
                }
                return new Local().toString();
              }
            }
            """)
        .assertNoWarnings();
  }

  public void testNativeMethodOnJsTypeSucceeds() {
    assertTranspileSucceeds(
            "test.Buggy",
            """
            import jsinterop.annotations.*;
            @JsType
            public class Buggy {
              @JsMethod
              public native void m();
              @JsProperty
              public native int getM();
            }
            """)
        .assertNoWarnings();
  }

  public void testNativeMethodNotJsMethodFails() {
    newTesterWithDefaults()
        .addNativeJsForCompilationUnit("test.Buggy", "// empty")
        .assertWithInlineMessages(
            "test.Buggy",
            """
            import jsinterop.annotations.*;
            public class Buggy {
              public native void m();
            > Error: [unusable-by-js] Native 'void Buggy.m()' is exposed to JavaScript without @JsMethod.
            }
            """);
  }

  public void testNativeJsTypeSucceeds() {
    assertTranspileSucceeds(
            "test.Buggy",
            """
            import jsinterop.annotations.*;
            @JsType(isNative=true) abstract class Buggy {
              public static native void m();
              protected static native void m(Object o);
              private static native void m(String o);
              public Buggy() { }
              protected Buggy(Object o) { }
              private Buggy(String o) { }
              public native void n();
              protected native void n(Object o);
              private native void n(String o);
              public abstract void o();
              protected abstract void o(Object o);
              abstract void o(String o);
            }
            @JsType(isNative=true) interface NativeInterface {
              void m();
              void m(Object o);
              void m(String o);
            }
            @JsType(isNative=true) abstract class NativeClass {
              public native String toString();
              public abstract int hashCode();
            }
            class NativeSubclass extends NativeClass {
              @JsConstructor public NativeSubclass() {}
              public String toString() { return null; }
              @JsMethod
              public boolean equals(Object obj) { return false; }
              public int hashCode() { return 0; }
            }
            class SubNativeSubclass extends NativeSubclass {
              @JsConstructor public SubNativeSubclass() {}
              public boolean equals(Object obj) { return false; }
            }
            """)
        .assertNoWarnings();
  }

  public void testNativeJsTypeFieldsSucceeds() {
    assertTranspileSucceeds(
            "test.Buggy",
            """
            import jsinterop.annotations.*;
            @JsType(isNative = true)
            public class Buggy {
              public static int f1;
              protected static int f2;
              private static int f3;
              public int f4;
              protected int f5;
              private int f6;
            }
            """)
        .assertNoWarnings();
  }

  public void testNativeJsTypeDefaultConstructorSucceeds() {
    assertTranspileSucceeds(
            "test.Buggy",
            """
            import jsinterop.annotations.*;
            @JsType(isNative = true)
            public class Buggy {}
            """)
        .assertNoWarnings();
  }

  public void testNonJsTypeExtendingNativeJsTypeWithInstanceMethodSucceeds() {
    assertTranspileSucceeds(
            "test.Buggy",
            """
            import jsinterop.annotations.*;
            @JsType(isNative=true) class Super {
              public native void m(Object o);
              public native void m(Object[] o);
            }
            @JsType public class Buggy extends Super {
              public void n(Object o) { }
            }
            """)
        .assertNoWarnings();
  }

  public void testClassesExtendingNativeJsTypeInterfaceWithOverlaySucceeds() {
    assertTranspileSucceeds(
            "test.Buggy",
            """
            import jsinterop.annotations.*;
            @JsType(isNative=true) interface Super {
              @JsOverlay default void fun() {}
            }
            @JsType(isNative=true) abstract class Buggy implements Super {
            }
            class JavaSubclass implements Super {
            }
            """)
        .assertNoWarnings();
  }

  public void testNonJsTypeExtendingNativeJsTypeWithInstanceMethodOverloadsSucceeds() {
    assertTranspileSucceeds(
            "test.Buggy",
            """
            import jsinterop.annotations.*;
            @JsType(isNative=true) class Super {
              public native void m(Object o);
              public native void m(int o);
            }
            public class Buggy extends Super {
              @JsConstructor public Buggy() {}
              public void m(Object o) { }
            }
            """)
        .assertNoWarnings();
  }

  public void testNonJsTypeWithNativeStaticMethodOverloadsSucceeds() {
    assertTranspileSucceeds(
            "test.Buggy",
            """
            import jsinterop.annotations.*;
            public class Buggy {
              @JsMethod public static native void m(Object o);
              @JsMethod public static native void m(int o);
            }
            """)
        .assertNoWarnings();
  }

  public void testNonJsTypeWithNativeInstanceMethodOverloadsSucceeds() {
    assertTranspileSucceeds(
            "Leaf",
            """
            import jsinterop.annotations.*;
            class Top {
              @JsMethod public void m(int o) {}
            }
            class SubTop extends Top {
              // Redefines m to be a setter
              @JsMethod public native void m(int o);
              @JsProperty public void setM(int m) { }
            }
            class SubSubTop extends SubTop {
              //  Adds a getter
              @JsProperty public int getM() { return 0; }
            }
            public class Leaf extends SubSubTop {
              // makes setter/getter pair native to define a different overload for the
              // JavaScript name
              @JsProperty public native void setM(int m);
              @JsProperty public native int getM();
              @JsMethod public void m(int o, Object opt_o) { }
            }
            """)
        .assertNoWarnings();
  }

  public void testOneLiveImplementationRuleViolationFails() {
    assertWithInlineMessages(
        "test.A",
        """
        import jsinterop.annotations.*;
        @JsType(isNative = true)
        interface I {
          void m();
        }
        @JsType
        interface J extends I {
          default void m() {}
        }
        abstract class A implements I, J {
          @JsMethod(name = "m") public void x() {}
        > Error: 'void A.x()' and 'void J.m()' cannot both use the same JavaScript name 'm'.
        }
        abstract class B implements J, I {
          @JsMethod(name = "m") public void y() {}
        > Error: 'void B.y()' and 'void J.m()' cannot both use the same JavaScript name 'm'.
        }
        """);
  }

  public void testOneLiveImplementationRuleComplianceSucceeds() {
    assertTranspileSucceeds(
            "test.A",
            """
            import jsinterop.annotations.*;
            @JsType(isNative = true)
            interface I {
              void m();
            }
            @JsType
            interface J extends I {
              default void m() {}
            }
            class A implements I, J {
              //  Redirects I.m and J.m to A.x
              @JsMethod public native void m();
              @JsMethod(name = "m") public void x() {}
            }
            class B implements J, I {
              //  Redirects I.m and J.m to B.y
              @JsMethod public native void m();
              @JsMethod(name = "m") public void y() {}
            }
            """)
        .assertNoWarnings();
  }

  public void testNonSingleOverloadImplementationFails() {
    assertWithInlineMessages(
        "test.Buggy",
        """
        import jsinterop.annotations.*;
        class Super {
          @JsMethod public void m(int o) { }
        }
        public class Buggy extends Super {
          @JsMethod public native void m(Object o);
          @JsMethod public void m(int o, Object opt_o) { }
        > Error: 'void Buggy.m(int, Object)' and 'void Super.m(int)' cannot both use the same JavaScript name 'm'.
        }
        """);
  }

  public void testNonJsTypeExtendsJsTypeSucceeds() {
    assertTranspileSucceeds(
            "test.Buggy",
            """
            import jsinterop.annotations.*;
            @JsType class Super {
              Super() {}
            }
            public class Buggy extends Super {
            }
            """)
        .assertNoWarnings();
  }

  public void testNonJsTypeImplementsJsTypeInterfaceSucceeds() {
    assertTranspileSucceeds(
            "test.Buggy",
            """
            import jsinterop.annotations.*;
            @JsType interface Interface {
            }
            public class Buggy implements Interface {
            }
            """)
        .assertNoWarnings();
  }

  public void testNonJsTypeInterfaceExtendsJsTypeInterfaceSucceeds() {
    assertTranspileSucceeds(
            "test.Buggy",
            """
            import jsinterop.annotations.*;
            @JsType interface Interface {
            }
            public interface Buggy extends Interface {
            }
            """)
        .assertNoWarnings();
  }

  public void testNonJsTypeExtendsNativeJsTypeSucceeds() {
    assertTranspileSucceeds(
            "test.Buggy",
            """
            import jsinterop.annotations.*;
            @JsType(isNative=true) class Super {
              public native void m();
            }
            public class Buggy extends Super {
              @JsConstructor Buggy() { }
              public void m() { }
            }
            """)
        .assertNoWarnings();
  }

  public void testNonJsTypeImplementsNativeJsTypeInterfaceSucceeds() {
    assertTranspileSucceeds(
            "test.Buggy",
            """
            import jsinterop.annotations.*;
            @JsType(isNative=true) interface Interface {
            }
            public class Buggy implements Interface {
            }
            """)
        .assertNoWarnings();
  }

  public void testNonJsTypeInterfaceExtendsNativeJsTypeInterfaceSucceeds() {
    newTesterWithDefaults()
        .addCompilationUnit("test.Buggy", "public interface Buggy extends Interface {}")
        .addCompilationUnit(
            "test.Interface",
            """
            import jsinterop.annotations.*;
            @JsType(isNative = true)
            public interface Interface {}
            """)
        .assertTranspileSucceeds()
        .assertNoWarnings();
  }

  public void testJsAsyncSucceeds() {
    assertTranspileSucceeds(
            "test.Buggy",
            """
            import jsinterop.annotations.*;
            @JsType(namespace = JsPackage.GLOBAL)
            class Promise {
            }
            @JsType(namespace = JsPackage.GLOBAL)
            interface IThenable {
            }
            class Buggy {
              @JsAsync
              public Promise a() { return null; }
              @JsAsync
              public IThenable b() { return null; }
            }
            @JsType
            class JsTypeBuggy {
              @JsIgnore
              @JsAsync
              public Promise c() { return null; }
            }
            """)
        .assertNoWarnings();
  }

  public void testJsAsyncFails() {
    assertWithInlineMessages(
        "test.Buggy",
        """
        import jsinterop.annotations.*;
        import java.util.List;
        @JsType(namespace = JsPackage.GLOBAL)
        class Promise {
        }
        class A {
          @JsAsync
          public <T> List<T> a() { return null; }
        > Error: JsAsync method 'List<T> A.a()' should return either 'IThenable' or 'Promise' but returns 'List<T>'.
          @JsAsync
          public <P extends Promise> P b() { return null; }
        > Error: JsAsync method 'P A.b()' should return either 'IThenable' or 'Promise' but returns 'P'.
          @JsAsync
          public String c() { return null; }
        > Error: JsAsync method 'String A.c()' should return either 'IThenable' or 'Promise' but returns 'String'.
          @JsAsync
          public Promise[] d() { return null; }
        > Error: JsAsync method 'Promise[] A.d()' should return either 'IThenable' or 'Promise' but returns 'Promise[]'.
          @JsAsync
          public double e() { return 0; }
        > Error: JsAsync method 'double A.e()' should return either 'IThenable' or 'Promise' but returns 'double'.
        }
        """);
  }

  public void testCustomIsInstanceSucceeds() {
    assertTranspileSucceeds(
            "test.Buggy",
            """
            import jsinterop.annotations.*;
            interface InterfaceWithCustomIsInstance {
              public static boolean $isInstance(Object o) { return true; }
            }
            class ClassWithCustomIsInstance {
              static boolean $isInstance(Object o) { return true; }
            }
            @JsType(isNative = true)
            interface NativeInterfaceWithCustomIsInstance {
              @JsOverlay
              static boolean $isInstance(Object o) { return true; }
            }
            @JsType(isNative = true)
            class NativeClassWithCustomIsInstance {
              @JsOverlay
              protected static boolean $isInstance(Object o) { return true; }
            }
            class Buggy {
              static void main() {
                Object o = null;
                boolean b = o instanceof InterfaceWithCustomIsInstance;
                b = o instanceof ClassWithCustomIsInstance;
                b = o instanceof NativeInterfaceWithCustomIsInstance;
                b = o instanceof NativeClassWithCustomIsInstance;
              }
            }
            """)
        .assertNoWarnings();
  }

  public void testCustomIsInstanceFails() {
    assertWithInlineMessages(
        "test.Buggy",
        """
        import jsinterop.annotations.*;
        interface BadIsInstanceVisibility {
          private static boolean $isInstance(Object o) { return true; }
          > Error: Custom '$isInstance' method 'boolean BadIsInstanceVisibility.$isInstance(Object o)' has to be non private.
        }
        class BadIsInstanceReturnType {
          static void $isInstance(Object o) { }
          > Error: Custom '$isInstance' method 'void BadIsInstanceReturnType.$isInstance(Object o)' has to return 'boolean'.
        }
        class BadIsInstanceMembership {
          boolean $isInstance(Object o) { return true; }
          > Error: Custom '$isInstance' method 'boolean BadIsInstanceMembership.$isInstance(Object o)' has to be static.
        }
        @JsType(isNative = true)
        class BadIsInstanceOnNativeType {
          static boolean $isInstance(Object o) { return true; }
          > Error: Native JsType method 'boolean BadIsInstanceOnNativeType.$isInstance(Object o)' should be native, abstract or JsOverlay.
        }
        @JsType(isNative = true)
        class BadNativeIsInstance {
          static native boolean $isInstance(Object o);
          > Error: Custom '$isInstance' method 'boolean BadNativeIsInstance.$isInstance(Object o)' cannot be native.
        }
        """);
  }

  public void testUnusableByJsSuppressionSucceeds() {
    assertTranspileSucceeds(
            "test.Buggy",
            """
            import jsinterop.annotations.*;
            class A {}
            @JsType @SuppressWarnings("unusable-by-js") // SuppressWarnings on the class.
            class B {
              public A field;
              public A t0(A a, A b) { return null; }
            }
            @JsType
            public class Buggy {
              @SuppressWarnings("unusable-by-js") // add SuppressWarnings to field.
              public A field;
              @SuppressWarnings({"unusable-by-js", "unused"}) // test multiple warnings.
              public A t0(A a, A b) { return null; } // add SuppressWarnings to the method.
              public void t1(
                @SuppressWarnings("unusable-by-js")A a,
                @SuppressWarnings("unusable-by-js")A b
              ) {} // add SuppressWarnings to parameters.
            }
            """)
        .assertNoWarnings();
  }

  public void testUsableByJsTypesSucceeds() {
    assertTranspileSucceeds(
            "test.A",
            """
            import jsinterop.annotations.*;
            @JsType public class A {}
            @JsType interface I<T> {
              void trigger(T t);
            }
            @JsFunction interface FI {void foo();}
            class List<T> {
              @JsMethod
              public T get() { return null; }
            }
            @JsEnum(isNative = true) enum NativeEnum { A; }
            class F {  // non-JsType class with >=1 instance JsMembers
              @JsMethod
              public void instanceMethod() {} // instance JsMethod

              @JsMethod
              public static void staticMethod() {} // static JsMethod
            }
            @JsType class MyJsType implements I<Void> {
              public void f1(boolean a, int b, double c) {} // primitive types work fine.
              public void f2(Boolean a, Double b, String c, Long l) {} // unboxed types work fine.
              public void f3(A a) {} // JsType works fine.
              public void f4(I a) {} // JsType interface works fine.
              public void f5(FI a) {} // JsFunction works fine.
              public void f7(Object a) {} // Java Object works fine.
              public void f8(boolean[] a) {} // array of primitive types work fine.
              public void f10(A[] a) {} // array of JsType works fine.
              public void f11(FI[] a) {} // array of JsFunction works fine.
              public void f12(Boolean[] a, Double[] b, String[] c) {} // array of unboxed types.
              public void f13(Object[] a) {} // Object[] works fine.
              public void f14(Object[][] a) {} // Object[][] works fine.
              public long f15(long a) { return 1l; } // long works fine.
              public long f16(long... a) { return 1l; } // varargs of allowable types works fine.
              // anonymous @JsConstructor class with unusable-by-js captures.
              private void f17(Integer a) { new A() { { f7(a); } }; }
              public void f18(List<NativeEnum> l) {} // Type parameterized by native JsEnum
              // succeeds
              public NativeEnum f19(NativeEnum e) { return null; } // Native JsEnum succeeds.
              public F f20() { return null; } // non-JsType class with JsMembers succeeds.
              public void trigger(Void v) {} // Void succeeds.
            }
            class Outer {
              {
                Integer i = 1;
                class A {
                   Integer f = i;
                }
              }
            }
            """)
        .assertNoWarnings();
  }

  public void testUnusableByNonJsMembersSucceeds() {
    assertTranspileSucceeds(
            "test.Buggy",
            """
            import jsinterop.annotations.*;
            class A {}
            @JsType public class Buggy {
              private A field;
              private A f1(A a) { return null; }
            }
            """)
        .assertNoWarnings();
  }

  public void testUnusableByJsWarns() {
    newTesterWithDefaults()
        .addFileToZipFile("native.zip", "test/C.native.js", "// empty")
        .assertWithInlineMessages(
            "test.Buggy",
            """
            import jsinterop.annotations.*;
            class A {}
            @JsType interface I {}
            class B implements I {}
            class C { // non-jstype class
              @JsMethod
              public static void fc1(A a) {} // JsMethod
            > Warning: [unusable-by-js] Type of parameter 'a' in 'void C.fc1(A a)' is not usable by but exposed to JavaScript.
              @JsMethod
              public native void fc2(A a); // native method
            > Warning: [unusable-by-js] Type of parameter 'a' in 'void C.fc2(A a)' is not usable by but exposed to JavaScript.
            }
            class D { // non-jstype class with JsProperty
              @JsProperty
              public static A a; // JsProperty
            > Warning: [unusable-by-js] Type 'A' of field 'D.a' is not usable by but exposed to JavaScript.
            }
            class E { // non-jstype class with only static JsMembers
              @JsProperty
              public static I i; // JsProperty
              @JsMethod
              public static void f(I i) {} // JsMethod
            }
            @JsFunction interface FI  { void f(A a); } // JsFunction method is checked.
            > Warning: [unusable-by-js] Type of parameter 'a' in 'void FI.f(A a)' is not usable by but exposed to JavaScript.
            class List<T> {
              @JsMethod
              public T get() { return null; }
            }
            @JsEnum enum MyJsEnum { A; }
            @JsType public class Buggy {
              public A f; // exported field
            > Warning: [unusable-by-js] Type 'A' of field 'Buggy.f' is not usable by but exposed to JavaScript.
              public A f1(A a) { return null; } // regular class fails.
            > Warning: [unusable-by-js] Return type of 'A Buggy.f1(A a)' is not usable by but exposed to JavaScript.
            > Warning: [unusable-by-js] Type of parameter 'a' in 'A Buggy.f1(A a)' is not usable by but exposed to JavaScript.
              public A[] f2(A[] a) { return null; } // array of regular class fails.
            > Warning: [unusable-by-js] Return type of 'A[] Buggy.f2(A[] a)' is not usable by but exposed to JavaScript.
            > Warning: [unusable-by-js] Type of parameter 'a' in 'A[] Buggy.f2(A[] a)' is not usable by but exposed to JavaScript.
              public Short f3(Short a) { return (short) 1; } // Short fails.
            > Warning: [unusable-by-js] Return type of 'Short Buggy.f3(Short a)' is not usable by but exposed to JavaScript.
            > Warning: [unusable-by-js] Type of parameter 'a' in 'Short Buggy.f3(Short a)' is not usable by but exposed to JavaScript.
              // non-JsType class that implements a JsType interface fails.
              public B f4(B a) { return null; }
            > Warning: [unusable-by-js] Return type of 'B Buggy.f4(B a)' is not usable by but exposed to JavaScript.
            > Warning: [unusable-by-js] Type of parameter 'a' in 'B Buggy.f4(B a)' is not usable by but exposed to JavaScript.
              public void f5(List<MyJsEnum> l) { } // parameterized by JsEnum fails
            > Warning: [unusable-by-js] Type of parameter 'l' in 'void Buggy.f5(List<MyJsEnum> l)' is not usable by but exposed to JavaScript.
              public void f6(List<List<MyJsEnum>> l) {} // parameterized by List<JsEnum> fails
            > Warning: [unusable-by-js] Type of parameter 'l' in 'void Buggy.f6(List<List<MyJsEnum>> l)' is not usable by but exposed to JavaScript.
              public void f7() { new Object() { @JsMethod void b(A a){} }; }
            > Warning: [unusable-by-js] Type of parameter 'a' in 'void <anonymous> extends Object.b(A a)' is not usable by but exposed to JavaScript.
              public E f8(E e) { return null; } // non-JsType class with only static jsmember fails.
            > Warning: [unusable-by-js] Return type of 'E Buggy.f8(E e)' is not usable by but exposed to JavaScript.
            > Warning: [unusable-by-js] Type of parameter 'e' in 'E Buggy.f8(E e)' is not usable by but exposed to JavaScript.
            }
            """)
        .assertLastMessage(
            "Suppress \"[unusable-by-js]\" warnings by adding a "
                + "`@SuppressWarnings(\"unusable-by-js\")` annotation to the "
                + "corresponding member.");
  }

  public void testUnusableByJsAccidentalOverrideSuppressionWarns() {
    assertTranspileSucceeds(
            "test.Buggy",
            """
            import jsinterop.annotations.*;
            @JsType
            interface Foo {
              @SuppressWarnings("unusable-by-js")
              void doIt(Class foo);
            }
            class Parent {
              public void doIt(Class x) {}
            }
            public class Buggy extends Parent implements Foo {}
            """)
        .assertNoWarnings();
    // TODO(b/37579830): This error should be emitted once accidental overrides are handled in
    //  restriction checking.
    //  "Line 10: [unusable-by-js] Type of parameter 'x' in "
    //      + "'void EntryPoint.Parent.doIt(Class)' (exposed by 'EntryPoint.Buggy') is not "
    //      + "usable by but exposed to JavaScript.");
  }

  public void testNullMarkedFails() {
    newTesterWithDefaults()
        // Define the annotation here since we don't have it as a dependency.
        .addCompilationUnit(
            "org.jspecify.annotations.NullMarked", "public @interface NullMarked {}")
        .addCompilationUnit(
            "test.Buggy",
            """
            @org.jspecify.annotations.NullMarked
            class NullMarkedType {
            }
            """)
        .assertTranspileFails()
        .assertErrorsWithoutSourcePosition(
            "@NullMarked annotation is not supported without enabling static analysis.");
  }

  public void testAutoValueExtendsFails() {
    newTesterWithDefaults()
        .addArgs("-optimizeautovalue")
        // Define the annotation here since we don't have it as a dependency.
        .addCompilationUnit(
            "com.google.auto.value.AutoValue",
            """
            public @interface AutoValue {
              public @interface Builder {}
            }
            """)
        .assertWithInlineMessages(
            "test.Buggy",
            """
            @com.google.auto.value.AutoValue
            class Foo {
              @com.google.auto.value.AutoValue.Builder
              static class Builder {}
            }
            class CustomFoo extends Foo {
            > Error: 'CustomFoo' cannot extend @AutoValue-related class 'Foo' when AutoValue optimization is enabled. (Also see https://errorprone.info/bugpattern/ExtendsAutoValue)
              static class CustomFooBuilder extends Foo.Builder {}
            > Error: 'CustomFooBuilder' cannot extend @AutoValue-related class 'Builder' when AutoValue optimization is enabled. (Also see https://errorprone.info/bugpattern/ExtendsAutoValue)
            }
            class CustomFooBuilder extends Foo.Builder {}
            > Error: 'CustomFooBuilder' cannot extend @AutoValue-related class 'Builder' when AutoValue optimization is enabled. (Also see https://errorprone.info/bugpattern/ExtendsAutoValue)
            class AutoValue_Fake extends Foo {
            > Error: 'AutoValue_Fake' cannot extend @AutoValue-related class 'Foo' when AutoValue optimization is enabled. (Also see https://errorprone.info/bugpattern/ExtendsAutoValue)
              static class FakeBuilder extends Foo.Builder {}
            > Error: 'FakeBuilder' cannot extend @AutoValue-related class 'Builder' when AutoValue optimization is enabled. (Also see https://errorprone.info/bugpattern/ExtendsAutoValue)
            }
            @javax.annotation.processing.Generated("other.Processor")
            class AutoValue_OtherGenerator extends Foo {
            > Error: 'AutoValue_OtherGenerator' cannot extend @AutoValue-related class 'Foo' when AutoValue optimization is enabled. (Also see https://errorprone.info/bugpattern/ExtendsAutoValue)
              static class OtherGeneratorBuilder extends Foo.Builder {}
            > Error: 'OtherGeneratorBuilder' cannot extend @AutoValue-related class 'Builder' when AutoValue optimization is enabled. (Also see https://errorprone.info/bugpattern/ExtendsAutoValue)
            }
            """);
  }

  public void testAutoValueExtendsSucceeds() {
    newTesterWithDefaults()
        .addArgs("-optimizeautovalue")
        // Define the annotation here since we don't have it as a dependency.
        .addCompilationUnit(
            "com.google.auto.value.AutoValue",
            """
            public @interface AutoValue {
              public @interface Builder {}
            }
            """)
        .addCompilationUnit(
            "test.Buggy",
            """
            @com.google.auto.value.AutoValue
            class Foo {
              @com.google.auto.value.AutoValue.Builder
              static class Builder {}
            }
            // Following are allowed since that's what AutoValue generates.
            @javax.annotation.processing.Generated("com.google.auto.value.processor.AutoValueProcessor")
            class AutoValue_Foo extends Foo {
              static class Builder extends Foo.Builder {}
            }
            @javax.annotation.processing.Generated("com.google.auto.value.processor.AutoValueProcessor")
            class $$AutoValue_Foo extends Foo {
              static class Builder extends Foo.Builder {}
            }
            """)
        .assertTranspileSucceeds()
        .assertNoWarnings();
  }

  public void testAutoBuilderExtendsFails() {
    newTesterWithDefaults()
        .addArgs("-optimizeautovalue")
        // Define the annotation here since we don't have it as a dependency.
        .addCompilationUnit(
            "com.google.auto.value.AutoBuilder",
            """
            public @interface AutoBuilder {}
            """)
        .assertWithInlineMessages(
            "test.Buggy",
            """
            @com.google.auto.value.AutoBuilder
            abstract class FooBuilder {}
            class CustomFooBuilder extends FooBuilder {}
            > Error: 'CustomFooBuilder' cannot extend @AutoValue-related class 'FooBuilder' when AutoValue optimization is enabled. (Also see https://errorprone.info/bugpattern/ExtendsAutoValue)
            @javax.annotation.processing.Generated("other.Processor")
            class AutoBuilder_OtherGenerator extends FooBuilder {}
            > Error: 'AutoBuilder_OtherGenerator' cannot extend @AutoValue-related class 'FooBuilder' when AutoValue optimization is enabled. (Also see https://errorprone.info/bugpattern/ExtendsAutoValue)
            """);
  }

  public void testAutoBuilderExtendsSucceeds() {
    newTesterWithDefaults()
        .addArgs("-optimizeautovalue")
        // Define the annotation here since we don't have it as a dependency.
        .addCompilationUnit(
            "com.google.auto.value.AutoBuilder",
            """
            public @interface AutoBuilder {}
            """)
        .addCompilationUnit(
            "test.Buggy",
            """
            @com.google.auto.value.AutoBuilder
            abstract class FooBuilder {}
            @com.google.auto.value.AutoBuilder
            interface InterfaceBuilder {}
            // Following are allowed since this is what AutoBuilder generates.
            @javax.annotation.processing.Generated("com.google.auto.value.processor.AutoBuilderProcessor")
            class AutoBuilder_FooBuilder extends FooBuilder {}
            class CustomInterfaceBuilder implements InterfaceBuilder {}
            """)
        .assertTranspileSucceeds()
        .assertNoWarnings();
  }

  public void testInterfacePrivateInstanceMethodJsMemberFails() {
    assertWithInlineMessages(
        "test.Buggy",
        """
        import jsinterop.annotations.*;
        interface Buggy {
          @JsMethod
          private void foo() {}
        > Error: Interface private member 'void Buggy.foo()' cannot be JsMethod nor JsProperty nor JsConstructor.
          @JsProperty
          private int getBar() { return 0; }
        > Error: Interface private member 'int Buggy.getBar()' cannot be JsMethod nor JsProperty nor JsConstructor.
        }
        """);
  }

  public void testInterfacePrivateInstanceMethodSucceeds() {
    assertTranspileSucceeds(
            "test.Buggy",
            """
            interface Buggy {
              private void foo() {}
            }
            """)
        .assertNoWarnings();
  }

  private void assertWithInlineMessages(String... compilationUnitsAndSources) {
    newTesterWithDefaults().assertWithInlineMessages(compilationUnitsAndSources);
  }

  private TranspileResult assertTranspileSucceeds(String compilationUnitName, String code) {
    return newTesterWithDefaults()
        .addCompilationUnit(compilationUnitName, code)
        .assertTranspileSucceeds();
  }
}
