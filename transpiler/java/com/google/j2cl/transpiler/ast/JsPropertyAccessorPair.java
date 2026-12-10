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

import static com.google.common.base.Preconditions.checkArgument;
import static com.google.common.base.Preconditions.checkNotNull;
import static com.google.common.base.Preconditions.checkState;
import static java.util.stream.Collectors.toMap;

import java.util.LinkedHashMap;
import java.util.stream.Stream;
import javax.annotation.Nullable;

/**
 * Represents a matched (or single-sided) JsProperty getter/setter pair.
 *
 * <p>At least one of {@code getter} or {@code setter} is non-null. When both are present, they
 * refer to the same JS property (same JS name, same staticness, and same JS namespace for static
 * members).
 */
public record JsPropertyAccessorPair(
    @Nullable MethodDescriptor getter, @Nullable MethodDescriptor setter) {

  public JsPropertyAccessorPair {
    checkArgument(getter != null || setter != null);
    checkArgument(
        getter == null || (getter.isJsPropertyGetter() && getter.getSimpleJsName() != null));
    checkArgument(
        setter == null || (setter.isJsPropertySetter() && setter.getSimpleJsName() != null));
    checkArgument(
        getter == null || setter == null || PropertyKey.of(getter).equals(PropertyKey.of(setter)));
  }

  /** Returns the getter if present, otherwise the setter. */
  public MethodDescriptor getGetterOrSetter() {
    return getter != null ? getter : setter;
  }

  public TypeDescriptor getTypeDescriptor() {
    return getter != null
        ? getter.getReturnTypeDescriptor()
        : setter.getParameterTypeDescriptors().getFirst();
  }

  public boolean isReadOnly() {
    return getter != null && setter == null;
  }

  /**
   * Returns whether {@code first} and {@code second} form a matching JsProperty getter/setter pair.
   */
  public static boolean isMatchingPair(MemberDescriptor first, MemberDescriptor second) {
    if (first.isJsPropertyGetter() && second.isJsPropertySetter()) {
      return isMatchingPair((MethodDescriptor) first, (MethodDescriptor) second);
    }
    if (first.isJsPropertySetter() && second.isJsPropertyGetter()) {
      return isMatchingPair((MethodDescriptor) second, (MethodDescriptor) first);
    }
    return false;
  }

  private static boolean isMatchingPair(MethodDescriptor getter, MethodDescriptor setter) {
    return getter.getSimpleJsName() != null
        && setter.getSimpleJsName() != null
        && PropertyKey.of(getter).equals(PropertyKey.of(setter));
  }

  /**
   * Creates a {@link JsPropertyAccessorPair} from a matching JsProperty getter and setter (in
   * either order).
   */
  public static JsPropertyAccessorPair create(MemberDescriptor first, MemberDescriptor second) {
    checkNotNull(second);
    return first.isJsPropertyGetter()
        ? new JsPropertyAccessorPair((MethodDescriptor) first, (MethodDescriptor) second)
        : new JsPropertyAccessorPair((MethodDescriptor) second, (MethodDescriptor) first);
  }

  /**
   * Collates JsProperty getter/setter methods from {@code members} into pairs, preserving
   * first-seen order. Non-accessor members and accessors with null JS names are ignored.
   */
  public static Stream<JsPropertyAccessorPair> streamFrom(
      Stream<? extends MemberDescriptor> members) {
    return members
        .filter(MethodDescriptor.class::isInstance)
        .map(MethodDescriptor.class::cast)
        .filter(m -> m.isJsProperty() && m.getSimpleJsName() != null)
        .collect(
            toMap(
                PropertyKey::of,
                JsPropertyAccessorPair::of,
                JsPropertyAccessorPair::merge,
                LinkedHashMap::new))
        .values()
        .stream();
  }

  private static JsPropertyAccessorPair of(MethodDescriptor accessor) {
    return accessor.isJsPropertyGetter()
        ? new JsPropertyAccessorPair(accessor, null)
        : new JsPropertyAccessorPair(null, accessor);
  }

  private static JsPropertyAccessorPair merge(
      JsPropertyAccessorPair existing, JsPropertyAccessorPair incoming) {
    return new JsPropertyAccessorPair(
        mergeAccessor(existing.getter, incoming.getter),
        mergeAccessor(existing.setter, incoming.setter));
  }

  @Nullable
  private static MethodDescriptor mergeAccessor(
      @Nullable MethodDescriptor existing, @Nullable MethodDescriptor incoming) {
    if (incoming == null) {
      return existing;
    }
    checkState(
        existing == null || existing.isNative() || incoming.isNative(),
        "Duplicate non-native JsProperty accessor: %s and %s",
        existing,
        incoming);
    return incoming;
  }

  private record PropertyKey(String name, boolean isStatic, @Nullable String namespace) {
    static PropertyKey of(MethodDescriptor method) {
      String jsName = checkNotNull(method.getSimpleJsName());
      // Omit namespace for instance members (which cannot declare a custom namespace) so inherited
      // getters and setters match across the type hierarchy, while scoping static members to their
      // JS namespace.
      return new PropertyKey(
          jsName, method.isStatic(), method.isStatic() ? method.getJsNamespace() : null);
    }
  }
}
