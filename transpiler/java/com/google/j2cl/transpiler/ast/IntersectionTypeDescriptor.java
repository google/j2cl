/*
 * Copyright 2017 Google Inc.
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

import static com.google.common.base.Preconditions.checkState;
import static com.google.common.collect.ImmutableList.toImmutableList;
import static com.google.common.collect.ImmutableSet.toImmutableSet;
import static com.google.j2cl.transpiler.ast.AstUtils.VERIFY_AST;
import static java.util.stream.Collectors.joining;

import com.google.auto.value.AutoValue;
import com.google.auto.value.extension.memoized.Memoized;
import com.google.common.base.Predicates;
import com.google.common.collect.ImmutableList;
import com.google.common.collect.ImmutableSet;
import com.google.j2cl.common.ThreadLocalInterner;
import com.google.j2cl.common.visitor.Processor;
import com.google.j2cl.common.visitor.Visitable;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Stream;
import javax.annotation.Nullable;

/**
 * An intersection type.
 *
 * <p>Intersection types in Java arise from intersection casts like {@code (A&B&C)} and type
 * variable upper bounds like {@code <T extends A&B>}
 */
@Visitable
@AutoValue
public abstract non-sealed class IntersectionTypeDescriptor extends TypeDescriptor {

  public abstract ImmutableList<TypeDescriptor> getIntersectionTypeDescriptors();

  @Override
  @Memoized
  public boolean isNullable() {
    // TODO(b/68725640): remove nullability for parts where is not relevant like this one.
    return getIntersectionTypeDescriptors().stream().allMatch(TypeDescriptor::isNullable);
  }

  @Override
  @Memoized
  public TypeDescriptor toRawTypeDescriptor() {
    return getFirstType().toRawTypeDescriptor();
  }

  /**
   * Returns the first type in the intersection.
   *
   * <p>Following the approach Java uses regarding erasure of intersection types, variables and
   * expression of intersection types are seen as being typed at the first component. J2cl inserts
   * the necessary casts when accessing members the other types in the intersection type.
   */
  @Memoized
  public TypeDescriptor getFirstType() {
    return getIntersectionTypeDescriptors().getFirst();
  }

  @Override
  public boolean isIntersection() {
    return true;
  }

  @Nullable
  @Override
  @Memoized
  public MethodDescriptor getFunctionalMethodDescriptor() {
    // Only intersections of interfaces, possibly with Object as the class component, can be
    // functional interfaces (JLS 4.9, 9.9).
    ImmutableList<TypeDescriptor> components =
        TypeDescriptors.isJavaLangObject(getFirstType())
            ? getIntersectionTypeDescriptors().subList(1, getIntersectionTypeDescriptors().size())
            : getIntersectionTypeDescriptors();
    if (!components.stream().allMatch(TypeDescriptor::isInterface)) {
      return null;
    }
    return AstUtils.getFunctionalMethodDescriptor(
        components.stream().map(DeclaredTypeDescriptor.class::cast).collect(toImmutableList()));
  }

  @Override
  @Nullable
  public TypeDeclaration getMetadataTypeDeclaration() {
    return toRawTypeDescriptor().getMetadataTypeDeclaration();
  }

  @Override
  public boolean isAssignableTo(TypeDescriptor that) {
    return getIntersectionTypeDescriptors()
        .stream()
        .anyMatch(typeDescriptor -> typeDescriptor.isAssignableTo(that));
  }

  @Override
  @Memoized
  public Set<TypeVariable> getAllTypeVariables() {
    return getIntersectionTypeDescriptors().stream()
        .flatMap(td -> td.getAllTypeVariables().stream())
        .collect(toImmutableSet());
  }

  @Override
  @Memoized
  public String getUniqueId() {
    return synthesizeIntersectionName(TypeDescriptor::getUniqueId);
  }

  @Override
  @Memoized
  public String getReadableDescription() {
    return synthesizeIntersectionName(TypeDescriptor::getReadableDescription);
  }

  private String synthesizeIntersectionName(Function<TypeDescriptor, String> nameFunction) {
    return getIntersectionTypeDescriptors().stream()
        .map(nameFunction)
        .collect(joining(" & ", "(", ")"));
  }

  @Override
  public IntersectionTypeDescriptor toNullable() {
    if (isNullable()) {
      return this;
    }

    return IntersectionTypeDescriptor.builder()
        .setIntersectionTypeDescriptors(
            getIntersectionTypeDescriptors().stream()
                .map(TypeDescriptor::toNullable)
                .collect(toImmutableList()))
        .build();
  }

  @Override
  public IntersectionTypeDescriptor toNonNullable() {
    if (!isNullable()) {
      return this;
    }

    return IntersectionTypeDescriptor.builder()
        .setIntersectionTypeDescriptors(
            getIntersectionTypeDescriptors().stream()
                .map(TypeDescriptor::toNonNullable)
                .collect(toImmutableList()))
        .build();
  }

  @Override
  public boolean canBeReferencedExternally() {
    return getIntersectionTypeDescriptors()
        .stream()
        .anyMatch(TypeDescriptor::canBeReferencedExternally);
  }

  @Override
  @Nullable
  public MethodDescriptor getMethodDescriptor(String methodName, TypeDescriptor... parameters) {
    for (TypeDescriptor typeDescriptor : getIntersectionTypeDescriptors()) {
      MethodDescriptor methodDescriptor =
          typeDescriptor.getMethodDescriptor(methodName, parameters);
      if (methodDescriptor != null) {
        return methodDescriptor;
      }
    }
    return null;
  }

  @Override
  Stream<TypeDescriptor> getParameterizationsInImpl(
      TypeVariable typeParameter, TypeDescriptor parameterizedType, Set<DescriptorPair> seen) {
    return getIntersectionTypeDescriptors().stream()
        .flatMap(
            typeDescriptor ->
                typeDescriptor.getParameterizationsIn(typeParameter, parameterizedType, seen));
  }

  @Override
  TypeDescriptor replaceInternalTypeDescriptors(TypeReplacer fn, ImmutableSet<TypeVariable> seen) {
    ImmutableList<TypeDescriptor> intersections = getIntersectionTypeDescriptors();
    ImmutableList<TypeDescriptor> newIntersections =
        replaceTypeDescriptors(intersections, fn, seen);
    if (!intersections.equals(newIntersections)) {
      return builder().setIntersectionTypeDescriptors(newIntersections).build();
    }
    return this;
  }

  @Override
  IntersectionTypeDescriptor specializeTypeVariables(
      Function<TypeVariable, ? extends TypeDescriptor> replacementTypeArgumentByTypeVariable,
      ImmutableSet<TypeVariable> seen) {
    if (AstUtils.isIdentityFunction(replacementTypeArgumentByTypeVariable)) {
      return this;
    }

    return builder()
        .setIntersectionTypeDescriptors(
            getIntersectionTypeDescriptors().stream()
                .map(
                    typeDescriptor ->
                        typeDescriptor.specializeTypeVariables(
                            replacementTypeArgumentByTypeVariable, seen))
                .collect(ImmutableList.toImmutableList()))
        .build();
  }

  @Override
  public IntersectionTypeDescriptor specializeTypeVariables(
      Function<TypeVariable, ? extends TypeDescriptor> replacementTypeArgumentByTypeVariable) {
    return specializeTypeVariables(replacementTypeArgumentByTypeVariable, ImmutableSet.of());
  }

  @Override
  @Nullable
  public DeclaredTypeDescriptor findSupertype(TypeDeclaration supertypeDeclaration) {
    return getIntersectionTypeDescriptors().stream()
        .map(td -> td.findSupertype(supertypeDeclaration))
        .filter(Predicates.notNull())
        .findFirst()
        .orElse(null);
  }

  @Override
  boolean isDenotable(ImmutableSet<TypeVariable> seen) {
    return false;
  }

  @Override
  boolean hasReferenceTo(TypeVariable typeVariable, ImmutableSet<TypeVariable> seen) {
    return getIntersectionTypeDescriptors().stream()
        .anyMatch(it -> it.hasReferenceTo(typeVariable, seen));
  }

  @Override
  String toStringInternal(ImmutableSet<TypeVariable> seen) {
    return getIntersectionTypeDescriptors().stream()
        .map(t -> t.toStringInternal(seen))
        .collect(joining(" & ", "(", ")"));
  }

  @Override
  TypeDescriptor acceptInternal(Processor processor) {
    return Visitor_IntersectionTypeDescriptor.visit(processor, this);
  }

  public static Builder builder() {
    return new AutoValue_IntersectionTypeDescriptor.Builder();
  }

  /** Builder for an IntersectionTypeDescriptor. */
  @AutoValue.Builder
  public abstract static class Builder {

    public abstract Builder setIntersectionTypeDescriptors(Iterable<TypeDescriptor> components);

    abstract IntersectionTypeDescriptor autoBuild();

    private static final ThreadLocalInterner<IntersectionTypeDescriptor> interner =
        new ThreadLocalInterner<>();

    @SuppressWarnings("ReferenceEquality")
    public IntersectionTypeDescriptor build() {
      IntersectionTypeDescriptor typeDescriptor = autoBuild();
      IntersectionTypeDescriptor internedTypeDescriptor = interner.intern(typeDescriptor);
      if (VERIFY_AST && internedTypeDescriptor == typeDescriptor) {
        ImmutableList<TypeDescriptor> components = typeDescriptor.getIntersectionTypeDescriptors();
        checkState(components.size() > 1);
        // There can be at most one class component and, if present, it must be the first one since
        // it determines the erasure of the intersection.
        checkState(
            components.stream().skip(1).noneMatch(t -> t.isClass() || t.isEnum()), components);
      }
      return internedTypeDescriptor;
    }
  }
}
