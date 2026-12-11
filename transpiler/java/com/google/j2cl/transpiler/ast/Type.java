/*
 * Copyright 2015 Google Inc.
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
import static com.google.common.base.Predicates.not;
import static com.google.common.collect.ImmutableList.toImmutableList;
import static com.google.common.collect.MoreCollectors.toOptional;
import static java.util.function.Predicate.isEqual;

import com.google.common.collect.ImmutableList;
import com.google.errorprone.annotations.CanIgnoreReturnValue;
import com.google.j2cl.common.HasSourcePosition;
import com.google.j2cl.common.SourcePosition;
import com.google.j2cl.common.visitor.Context;
import com.google.j2cl.common.visitor.NestedTypeTraversal;
import com.google.j2cl.common.visitor.Processor;
import com.google.j2cl.common.visitor.Visitable;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.function.Predicate;
import java.util.stream.Stream;
import javax.annotation.Nullable;

/** A node that represents a Java Type declaration in the compilation unit. */
@Visitable
@Context
public class Type extends Node implements HasSourcePosition, HasJsNameInfo, HasReadableDescription {
  private final TypeDeclaration typeDeclaration;
  @Visitable List<Member> members = new ArrayList<>();
  @Visitable List<Type> types = new ArrayList<>();
  @Visitable List<Statement> loadTimeStatements = new ArrayList<>();
  private final SourcePosition sourcePosition;
  private boolean isAbstract;
  private DeclaredTypeDescriptor superTypeDescriptor;
  private ImmutableList<DeclaredTypeDescriptor> superInterfaceTypeDescriptors;
  private boolean isOptimizedEnum;

  private Type(
      SourcePosition sourcePosition,
      TypeDeclaration typeDeclaration,
      List<Member> members,
      List<Type> types,
      List<Statement> loadTimeStatements,
      DeclaredTypeDescriptor superTypeDescriptor,
      ImmutableList<DeclaredTypeDescriptor> superInterfaceTypeDescriptors,
      boolean isAbstract,
      boolean isOptimizedEnum) {
    this.sourcePosition = checkNotNull(sourcePosition);
    this.typeDeclaration = checkNotNull(typeDeclaration);
    checkArgument(
        typeDeclaration.isInterface() || typeDeclaration.isClass() || typeDeclaration.isEnum());
    if (isOptimizedEnum) {
      checkState(typeDeclaration.isEnum());
    }
    this.members.addAll(members);
    this.types.addAll(types);
    this.loadTimeStatements.addAll(loadTimeStatements);
    this.superTypeDescriptor = superTypeDescriptor;
    this.superInterfaceTypeDescriptors = superInterfaceTypeDescriptors;
    this.isAbstract = isAbstract;
    this.isOptimizedEnum = isOptimizedEnum;
  }

  /**
   * Returns the TypeDescriptor for this Type parametrized by the type variables from the
   * declaration.
   */
  public DeclaredTypeDescriptor getTypeDescriptor() {
    return getDeclaration().toDescriptor();
  }

  public boolean containsMethod(Predicate<MethodDescriptor> methodPredicate) {
    return streamMethods().map(Method::getDescriptor).anyMatch(methodPredicate);
  }

  @Nullable
  public Method getMethod(Predicate<MethodDescriptor> methodPredicate) {
    return streamMethods()
        .filter(m -> methodPredicate.test(m.getDescriptor()))
        .collect(toOptional())
        .orElse(null);
  }

  public void setAbstract(boolean isAbstract) {
    this.isAbstract = isAbstract;
  }

  public boolean isAbstract() {
    return isAbstract;
  }

  public boolean isEnum() {
    return typeDeclaration.isEnum();
  }

  public boolean isEnumOrSubclass() {
    return isEnum() || (getSuperTypeDescriptor() != null && getSuperTypeDescriptor().isEnum());
  }

  public boolean isOptimizedEnum() {
    return isOptimizedEnum;
  }

  public void setOptimizedEnum(boolean optimizedEnum) {
    checkState(isEnum());
    isOptimizedEnum = optimizedEnum;
  }

  public boolean isInterface() {
    return typeDeclaration.isInterface();
  }

  public boolean isClass() {
    return typeDeclaration.isClass();
  }

  public boolean isJavaRecord() {
    return getDeclaration().isJavaRecord();
  }

  public boolean isKotlinDataClass() {
    return getDeclaration().isKotlinDataClass();
  }

  public TypeDeclaration getOverlaidTypeDeclaration() {
    return typeDeclaration.getOverlaidTypeDeclaration();
  }

  public boolean isOverlayImplementation() {
    return typeDeclaration.getOverlaidTypeDeclaration() != null;
  }

  public TypeDeclaration getUnderlyingTypeDeclaration() {
    return isOverlayImplementation() ? getOverlaidTypeDeclaration() : getDeclaration();
  }

  public boolean isJsEnum() {
    return typeDeclaration.isJsEnum();
  }

  public boolean isJsFunctionInterface() {
    return typeDeclaration.isJsFunctionInterface();
  }

  public boolean isJsFunctionImplementation() {
    return typeDeclaration.isJsFunctionImplementation();
  }

  public List<Type> getTypes() {
    return types;
  }

  public void addType(Type type) {
    types.add(type);
  }

  public void addTypes(List<Type> types) {
    types.forEach(this::addType);
  }

  public List<Member> getMembers() {
    return members;
  }

  public void addMember(Member member) {
    members.add(checkNotNull(member));
  }

  public void addMember(int position, Member member) {
    members.add(position, checkNotNull(member));
  }

  public void addMembers(Collection<? extends Member> newMembers) {
    members.addAll(newMembers);
  }

  public ImmutableList<Field> getFields() {
    return streamFields().collect(toImmutableList());
  }

  public Stream<Field> streamFields() {
    return members.stream().filter(Member::isField).map(Field.class::cast);
  }

  /**
   * Since enum fields are just tracked as static final fields in Type we want to be able to
   * distinguish enum fields from static fields created in the enum body.
   */
  public ImmutableList<Field> getEnumFields() {
    return streamEnumFields().collect(toImmutableList());
  }

  public Stream<Field> streamEnumFields() {
    return streamFields().filter(Field::isEnumField);
  }

  public ImmutableList<Method> getMethods() {
    return streamMethods().collect(toImmutableList());
  }

  public Stream<Method> streamMethods() {
    return members.stream().filter(Member::isMethod).map(Method.class::cast);
  }

  public boolean hasInstanceInitializerBlocks() {
    return streamInstanceInitializerBlocks().findAny().isPresent();
  }

  public void addInstanceInitializerBlock(Block instanceInitializer) {
    members.add(
        InitializerBlock.builder()
            .setBody(instanceInitializer)
            .setSourcePosition(instanceInitializer.getSourcePosition())
            .setDescriptor(getTypeDescriptor().getInitMethodDescriptor())
            .build());
  }

  public void addStaticInitializerBlock(Block staticInitializer) {
    members.add(
        InitializerBlock.builder()
            .setBody(staticInitializer)
            .setSourcePosition(staticInitializer.getSourcePosition())
            .setDescriptor(getTypeDescriptor().getClinitMethodDescriptor())
            .build());
  }

  public void addStaticInitializerBlock(int index, Block staticInitializer) {
    members.add(
        index,
        InitializerBlock.builder()
            .setBody(staticInitializer)
            .setSourcePosition(staticInitializer.getSourcePosition())
            .setDescriptor(getTypeDescriptor().getClinitMethodDescriptor())
            .build());
  }

  public void addLoadTimeStatement(Statement loadTimeStatement) {
    loadTimeStatements.add(loadTimeStatement);
  }

  public List<Statement> getLoadTimeStatements() {
    return loadTimeStatements;
  }

  public TypeDeclaration getEnclosingTypeDeclaration() {
    return typeDeclaration.getEnclosingTypeDeclaration();
  }

  public void setSuperTypeDescriptor(DeclaredTypeDescriptor superTypeDescriptor) {
    this.superTypeDescriptor = superTypeDescriptor;
  }

  public DeclaredTypeDescriptor getSuperTypeDescriptor() {
    return superTypeDescriptor;
  }

  public void setSuperInterfaceTypeDescriptors(
      ImmutableList<DeclaredTypeDescriptor> superInterfaceTypeDescriptors) {
    this.superInterfaceTypeDescriptors = superInterfaceTypeDescriptors;
  }

  public List<DeclaredTypeDescriptor> getSuperInterfaceTypeDescriptors() {
    return superInterfaceTypeDescriptors;
  }

  public Stream<DeclaredTypeDescriptor> getSuperTypesStream() {
    DeclaredTypeDescriptor superTypeDescriptor = this.superTypeDescriptor;
    if (isInterface()) {
      // Add java.lang.Object as an implicit supertype of interfaces.
      checkState(superTypeDescriptor == null);
      superTypeDescriptor = TypeDescriptors.get().javaLangObject;
    }
    return Stream.concat(
        getSuperInterfaceTypeDescriptors().stream(), Stream.ofNullable(superTypeDescriptor));
  }

  public TypeDeclaration getDeclaration() {
    return typeDeclaration;
  }

  public ImmutableList<Field> getInstanceFields() {
    return streamInstanceFields().collect(toImmutableList());
  }

  public Stream<Field> streamInstanceFields() {
    return streamFields().filter(not(Member::isStatic));
  }

  public ImmutableList<Field> getStaticFields() {
    return streamStaticFields().collect(toImmutableList());
  }

  public Stream<Field> streamStaticFields() {
    return streamFields().filter(Member::isStatic);
  }

  public Stream<InitializerBlock> streamStaticInitializerBlocks() {
    return members.stream()
        .filter(Member::isStatic)
        .filter(Member::isInitializerBlock)
        .map(InitializerBlock.class::cast);
  }

  public Stream<InitializerBlock> streamInstanceInitializerBlocks() {
    return members.stream()
        .filter(not(Member::isStatic))
        .filter(Member::isInitializerBlock)
        .map(InitializerBlock.class::cast);
  }

  public boolean hasConstructors() {
    return streamConstructors().findAny().isPresent();
  }

  public ImmutableList<Method> getConstructors() {
    return streamConstructors().collect(toImmutableList());
  }

  public Stream<Method> streamConstructors() {
    return streamMethods().filter(Member::isConstructor);
  }

  @Nullable
  public Method getDefaultConstructor() {
    return getMethod(isEqual(getTypeDescriptor().getDefaultConstructorMethodDescriptor()));
  }

  /**
   * Returns the constructor in the super type that is the target of an implicit (or parameterless)
   * super() call from a constructor in this type.
   *
   * <p>Note: This resolves against {@code getSuperTypeDescriptor()} rather than {@code
   * getTypeDescriptor().getSuperTypeDescriptor()}. These are not necessarily the same; some passes
   * (e.g. {@code OptimizeAutoValue}) replace the super type of the {@code Type} without updating
   * its declaration, and the implicit super() call needs to target a constructor in the actual
   * super type.
   */
  @Nullable
  public MethodDescriptor getImplicitSuperCallTarget() {
    return getSuperTypeDescriptor().getImplicitConstructorTarget(getTypeDescriptor());
  }

  /** Returns the primary constructor if the the type has one. */
  @Nullable
  public Method getPrimaryConstructor() {
    var superDelegatingConstructors =
        streamConstructors().filter(not(AstUtils::hasThisCall)).limit(2).collect(toImmutableList());
    return superDelegatingConstructors.size() != 1 ? null : superDelegatingConstructors.getFirst();
  }

  /**
   * Returns the canonical constructor for this record type, or null if it does not have one. Throws
   * if the type is not a record.
   */
  @Nullable
  public Method getRecordCanonicalConstructor() {
    return getMethod(
        getTypeDescriptor().getRecordCanonicalConstructorDescriptor()::isSameSignature);
  }

  @Override
  public String getSimpleJsName() {
    return typeDeclaration.getSimpleJsName();
  }

  @Override
  public String getJsNamespace() {
    return typeDeclaration.getJsNamespace();
  }

  @Override
  public String getQualifiedJsName() {
    return typeDeclaration.getQualifiedJsName();
  }

  @Override
  public boolean isNative() {
    return typeDeclaration.isNative();
  }

  @Override
  public SourcePosition getSourcePosition() {
    return sourcePosition;
  }

  @Override
  public String getReadableDescription() {
    return getDeclaration().getReadableDescription();
  }

  @Override
  Node acceptInternal(Processor processor) {
    if (isSkippedNestedType(processor)) {
      return this;
    }
    return Visitor_Type.visit(processor, this);
  }

  /**
   * Returns whether {@code processor} skips this type because it reaches it from the code that
   * declares it, i.e. as a nested, local or anonymous type.
   *
   * <p>These types are part of the code that declares them until they are flattened (see {@code
   * MoveNestedClassesToTop}), and throughout J2KT. Since passes usually process each type on its
   * own, processors can skip them: {@link NestedTypeTraversal#SKIP} visits the traversal root and
   * the top-level types of a compilation unit, but no types nested in them. Traversals that start
   * below a compilation unit, e.g. at a type or a method, have to declare whether they visit them,
   * so that they do not silently process them as if they belonged to the node where the traversal
   * started.
   */
  private boolean isSkippedNestedType(Processor processor) {
    Object parent = processor.getParent();
    if (parent == null || parent instanceof CompilationUnit) {
      // This type is the root of the traversal or a top-level type of the compilation unit, as is
      // every type once the compilation unit is flattened.
      return false;
    }
    return switch (processor.getNestedTypeTraversal()) {
      case VISIT -> false;
      case SKIP -> true;
      case UNSPECIFIED -> {
        checkState(
            processor.getParents().anyMatch(CompilationUnit.class::isInstance),
            "%s reached nested type '%s' without declaring whether it visits nested types; pass"
                + " NestedTypeTraversal.SKIP or NestedTypeTraversal.VISIT to its constructor.",
            processor.getClass().getName(),
            getDeclaration().getQualifiedSourceName());
        yield false;
      }
    };
  }

  /** Synthesizes a getter and a holder for a lazily initialized field. */
  public void synthesizeLazilyInitializedField(
      String fieldName, Expression initializationExpression, MethodDescriptor lazyFieldGetter) {
    TypeDescriptor expressionTypeDescriptor = initializationExpression.getTypeDescriptor();

    FieldDescriptor holderFieldDescriptor =
        getLazyFieldHolderFieldDescriptor(getTypeDescriptor(), expressionTypeDescriptor, fieldName);

    // Creates the member that will hold the value.
    addMember(
        Field.builderFrom(holderFieldDescriptor).setSourcePosition(SourcePosition.NONE).build());

    // Synthesizes the getter:
    // $get<fieldName>() {
    //   if (<fieldName> != null) {
    //     return <fieldName>;
    //   }
    //   <fieldName> = <initializationExpression>;
    //   return <fieldName>;
    // }
    addMember(
        Method.builder()
            .setMethodDescriptor(lazyFieldGetter)
            .addStatements(
                IfStatement.builder()
                    .setConditionExpression(
                        FieldAccess.builderFrom(holderFieldDescriptor).build().infixNotEqualsNull())
                    .setThenStatement(
                        ReturnStatement.builder()
                            .setExpression(FieldAccess.builderFrom(holderFieldDescriptor).build())
                            .setSourcePosition(SourcePosition.NONE)
                            .build())
                    .setSourcePosition(SourcePosition.NONE)
                    .build(),
                FieldAccess.builderFrom(holderFieldDescriptor)
                    .build()
                    .infixAssign(initializationExpression)
                    .makeStatement(SourcePosition.NONE),
                ReturnStatement.builder()
                    .setExpression(FieldAccess.builderFrom(holderFieldDescriptor).build())
                    .setSourcePosition(SourcePosition.NONE)
                    .build())
            .setSourcePosition(SourcePosition.NONE)
            .build());
  }

  private static FieldDescriptor getLazyFieldHolderFieldDescriptor(
      DeclaredTypeDescriptor enclosingTypeDescriptor,
      TypeDescriptor fieldTypeDescriptor,
      String name) {
    return FieldDescriptor.builder()
        .setName(name)
        .setTypeDescriptor(fieldTypeDescriptor)
        .setEnclosingTypeDescriptor(enclosingTypeDescriptor)
        .setOrigin(FieldDescriptor.FieldOrigin.SYNTHETIC_FIELD)
        .setStatic(true)
        .build();
  }

  public Builder toBuilder() {
    return builder()
        .setSourcePosition(this.getSourcePosition())
        .setTypeDeclaration(this.getDeclaration())
        .setMembers(this.getMembers())
        .setTypes(this.getTypes())
        .setLoadTimeStatements(this.getLoadTimeStatements())
        .setSuperTypeDescriptor(this.getSuperTypeDescriptor())
        .setSuperInterfaceTypeDescriptors(this.getSuperInterfaceTypeDescriptors())
        .setAbstract(this.isAbstract())
        .setOptimizedEnum(this.isOptimizedEnum());
  }

  public static Builder builder() {
    return new Builder();
  }

  public static Builder builderFrom(TypeDeclaration typeDeclaration) {
    return builder().setSourcePosition(SourcePosition.NONE).setTypeDeclaration(typeDeclaration);
  }

  /** A Builder for Type. */
  public static class Builder {
    private TypeDeclaration typeDeclaration;
    private List<Member> members = new ArrayList<>();
    private List<Type> types = new ArrayList<>();
    private List<Statement> loadTimeStatements = new ArrayList<>();
    private SourcePosition sourcePosition;
    private DeclaredTypeDescriptor superTypeDescriptor;
    private ImmutableList<DeclaredTypeDescriptor> superInterfaceTypeDescriptors;
    private boolean isAbstract;
    private boolean isOptimizedEnum;

    @CanIgnoreReturnValue
    public Builder setTypeDeclaration(TypeDeclaration typeDeclaration) {
      this.typeDeclaration = typeDeclaration;
      this.isAbstract = typeDeclaration.isAbstract();
      this.superTypeDescriptor = typeDeclaration.getSuperTypeDescriptor();
      this.superInterfaceTypeDescriptors = typeDeclaration.getInterfaceTypeDescriptors();
      return this;
    }

    @CanIgnoreReturnValue
    public Builder setSourcePosition(SourcePosition sourcePosition) {
      this.sourcePosition = sourcePosition;
      return this;
    }

    @CanIgnoreReturnValue
    public Builder setMembers(Collection<? extends Member> members) {
      this.members = new ArrayList<>(members);
      return this;
    }

    @CanIgnoreReturnValue
    public Builder setTypes(Collection<Type> types) {
      this.types = new ArrayList<>(types);
      return this;
    }

    @CanIgnoreReturnValue
    public Builder setLoadTimeStatements(Collection<Statement> loadTimeStatements) {
      this.loadTimeStatements = new ArrayList<>(loadTimeStatements);
      return this;
    }

    @CanIgnoreReturnValue
    public Builder setAbstract(boolean isAbstract) {
      this.isAbstract = isAbstract;
      return this;
    }

    @CanIgnoreReturnValue
    public Builder setSuperTypeDescriptor(@Nullable DeclaredTypeDescriptor superTypeDescriptor) {
      this.superTypeDescriptor = superTypeDescriptor;
      return this;
    }

    @CanIgnoreReturnValue
    public Builder setSuperInterfaceTypeDescriptors(
        List<DeclaredTypeDescriptor> superInterfaceTypeDescriptors) {
      this.superInterfaceTypeDescriptors = ImmutableList.copyOf(superInterfaceTypeDescriptors);
      return this;
    }

    @CanIgnoreReturnValue
    public Builder setOptimizedEnum(boolean isOptimizedEnum) {
      this.isOptimizedEnum = isOptimizedEnum;
      return this;
    }

    public Type build() {
      return new Type(
          sourcePosition,
          typeDeclaration,
          members,
          types,
          loadTimeStatements,
          superTypeDescriptor,
          superInterfaceTypeDescriptors,
          isAbstract,
          isOptimizedEnum);
    }
  }
}
