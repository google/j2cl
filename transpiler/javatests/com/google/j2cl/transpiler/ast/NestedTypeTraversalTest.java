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
package com.google.j2cl.transpiler.ast;

import static com.google.common.truth.Truth.assertThat;
import static org.junit.Assert.assertThrows;

import com.google.common.base.Throwables;
import com.google.j2cl.common.SourcePosition;
import com.google.j2cl.common.visitor.NestedTypeTraversal;
import com.google.j2cl.common.visitor.ProcessorError;
import com.google.j2cl.transpiler.ast.TypeDeclaration.Kind;
import java.util.ArrayList;
import java.util.List;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.junit.runners.JUnit4;

@RunWith(JUnit4.class)
public final class NestedTypeTraversalTest {

  // A compilation unit that declares:
  //
  //   class Outer {
  //     void m() {
  //       class Local {}
  //       new Object() {}; // Anonymous
  //     }
  //     class Nested {}
  //   }
  private final Type outer = newType("test.Outer");
  private final Type nested = newType("test.Outer.Nested");
  private final Type local = newType("test.Outer.Local");
  private final Type anonymous = newType("test.Outer.Anonymous");
  private final Method method = newMethod(outer, local, anonymous);
  private final CompilationUnit compilationUnit = CompilationUnit.createSynthetic("test");

  public NestedTypeTraversalTest() {
    outer.addMember(method);
    outer.addType(nested);
    compilationUnit.addType(outer);
  }

  @Test
  public void unspecifiedVisitsNestedTypesFromCompilationUnit() {
    assertThat(enteredTypes(compilationUnit, NestedTypeTraversal.UNSPECIFIED))
        .containsExactly(
            "test.Outer", "test.Outer.Local", "test.Outer.Anonymous", "test.Outer.Nested");
  }

  @Test
  public void unspecifiedFailsOnNestedTypesBelowCompilationUnit() {
    ProcessorError errorFromType =
        assertThrows(
            ProcessorError.class, () -> enteredTypes(outer, NestedTypeTraversal.UNSPECIFIED));
    assertThat(Throwables.getRootCause(errorFromType))
        .hasMessageThat()
        .contains("reached nested type 'test.Outer.Local' without declaring");

    ProcessorError errorFromMethod =
        assertThrows(
            ProcessorError.class, () -> enteredTypes(method, NestedTypeTraversal.UNSPECIFIED));
    assertThat(Throwables.getRootCause(errorFromMethod))
        .hasMessageThat()
        .contains("reached nested type 'test.Outer.Local' without declaring");
  }

  @Test
  public void visitVisitsNestedTypes() {
    assertThat(enteredTypes(compilationUnit, NestedTypeTraversal.VISIT))
        .containsExactly(
            "test.Outer", "test.Outer.Local", "test.Outer.Anonymous", "test.Outer.Nested");
    assertThat(enteredTypes(outer, NestedTypeTraversal.VISIT))
        .containsExactly(
            "test.Outer", "test.Outer.Local", "test.Outer.Anonymous", "test.Outer.Nested");
    assertThat(enteredTypes(method, NestedTypeTraversal.VISIT))
        .containsExactly("test.Outer.Local", "test.Outer.Anonymous");
  }

  @Test
  public void skipVisitsOnlyTraversalRootAndTopLevelTypes() {
    assertThat(enteredTypes(compilationUnit, NestedTypeTraversal.SKIP))
        .containsExactly("test.Outer");
    assertThat(enteredTypes(outer, NestedTypeTraversal.SKIP)).containsExactly("test.Outer");
    assertThat(enteredTypes(nested, NestedTypeTraversal.SKIP)).containsExactly("test.Outer.Nested");
    assertThat(enteredTypes(method, NestedTypeTraversal.SKIP)).isEmpty();
  }

  @Test
  public void skipInvokesNoCallbacksOnSkippedTypes() {
    // Unlike skipping types by overriding enterType or shouldProcessType, skipped types do not get
    // any callback, e.g. exitType or rewriteType.
    assertThat(visitorCallbacks(outer, NestedTypeTraversal.SKIP))
        .containsExactly("enterType test.Outer", "exitType test.Outer")
        .inOrder();
    assertThat(visitorCallbacks(method, NestedTypeTraversal.SKIP)).isEmpty();
    assertThat(rewriterCallbacks(outer, NestedTypeTraversal.SKIP))
        .containsExactly("shouldProcessType test.Outer", "rewriteType test.Outer")
        .inOrder();
    assertThat(rewriterCallbacks(method, NestedTypeTraversal.SKIP)).isEmpty();
  }

  /** Returns the names of the types entered by a visitor traversing from {@code root}. */
  private static List<String> enteredTypes(Node root, NestedTypeTraversal nestedTypeTraversal) {
    List<String> enteredTypes = new ArrayList<>();
    root.accept(
        new AbstractVisitor(nestedTypeTraversal) {
          @Override
          public boolean enterType(Type type) {
            enteredTypes.add(type.getDeclaration().getQualifiedSourceName());
            return true;
          }
        });
    return enteredTypes;
  }

  /** Returns the type callbacks invoked on a visitor traversing from {@code root}. */
  private static List<String> visitorCallbacks(Node root, NestedTypeTraversal nestedTypeTraversal) {
    List<String> callbacks = new ArrayList<>();
    root.accept(
        new AbstractVisitor(nestedTypeTraversal) {
          @Override
          public boolean enterType(Type type) {
            callbacks.add("enterType " + type.getDeclaration().getQualifiedSourceName());
            return true;
          }

          @Override
          public void exitType(Type type) {
            callbacks.add("exitType " + type.getDeclaration().getQualifiedSourceName());
          }
        });
    return callbacks;
  }

  /** Returns the type callbacks invoked on a rewriter traversing from {@code root}. */
  private static List<String> rewriterCallbacks(
      Node root, NestedTypeTraversal nestedTypeTraversal) {
    List<String> callbacks = new ArrayList<>();
    root.accept(
        new AbstractRewriter(nestedTypeTraversal) {
          @Override
          public boolean shouldProcessType(Type type) {
            callbacks.add("shouldProcessType " + type.getDeclaration().getQualifiedSourceName());
            return true;
          }

          @Override
          public Type rewriteType(Type type) {
            callbacks.add("rewriteType " + type.getDeclaration().getQualifiedSourceName());
            return type;
          }
        });
    return callbacks;
  }

  /** Returns a method of {@code type} that declares {@code local} and creates {@code anonymous}. */
  private static Method newMethod(Type type, Type local, Type anonymous) {
    return Method.builder()
        .setMethodDescriptor(
            MethodDescriptor.builder()
                .setEnclosingTypeDescriptor(type.getTypeDescriptor())
                .setName("m")
                .build())
        .setStatements(
            new LocalClassDeclarationStatement(local, SourcePosition.NONE),
            NewInstance.builderFrom(
                    MethodDescriptor.builder()
                        .setEnclosingTypeDescriptor(anonymous.getTypeDescriptor())
                        .setConstructor(true)
                        .build())
                .setAnonymousInnerClass(anonymous)
                .build()
                .makeStatement(SourcePosition.NONE))
        .setSourcePosition(SourcePosition.NONE)
        .build();
  }

  private static Type newType(String qualifiedSourceName) {
    return Type.builderFrom(
            TypeDeclaration.builder()
                .setKind(Kind.CLASS)
                .setQualifiedSourceName(qualifiedSourceName)
                .build())
        .build();
  }
}
