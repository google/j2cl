/*
 * Copyright 2026 Google Inc.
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
package autobuilder_inc;

import static com.google.j2cl.integration.testing.Asserts.assertEquals;
import static com.google.j2cl.integration.testing.Asserts.assertNotNull;

public class Main {

  public static void main(String... args) {
    // Note that we created two copies of each class to increase variety and avoid potential
    // optimizations that wouldn't be applicable in real life.

    autobuilder.Main.main(args);

    ComponentA componentA =
        ComponentA.builder()
            .setIntField(1)
            .setBooleanField(false)
            .setStringField("hello")
            .setDoubleField(42d)
            .build();
    assertEquals(1, componentA.intField());
    assertEquals(false, componentA.booleanField());
    assertEquals(42d, componentA.doubleField());
    assertEquals("hello", componentA.stringField());
    CompositeA compositeA =
        CompositeA.builder()
            .setIntField(10)
            .setBooleanField(true)
            .setStringField("world")
            .setDoubleField(100d)
            .setComponentField(componentA)
            .build();
    assertEquals(10, compositeA.intField());
    assertEquals(true, compositeA.booleanField());
    assertEquals("world", compositeA.stringField());
    assertEquals(100d, compositeA.doubleField());
    assertEquals(componentA, compositeA.componentField());
    assertEquals(componentA.hashCode(), compositeA.componentField().hashCode());
    assertNotNull(compositeA.toString());

    ComponentB componentB =
        ComponentB.builder()
            .setIntField(2)
            .setBooleanField(false)
            .setStringField("hello")
            .setDoubleField(43d)
            .build();
    assertEquals(2, componentB.intField());
    assertEquals(false, componentB.booleanField());
    assertEquals(43d, componentB.doubleField());
    assertEquals("hello", componentB.stringField());
    CompositeB compositeB =
        CompositeB.builder()
            .setIntField(11)
            .setBooleanField(true)
            .setStringField("world")
            .setDoubleField(101d)
            .setComponentField(componentB)
            .build();
    assertEquals(11, compositeB.intField());
    assertEquals(true, compositeB.booleanField());
    assertEquals("world", compositeB.stringField());
    assertEquals(101d, compositeB.doubleField());
    assertEquals(componentB, compositeB.componentField());
    assertEquals(componentB.hashCode(), compositeB.componentField().hashCode());
    assertNotNull(compositeB.toString());
  }
}
