/*
 * Copyright 2020 Google Inc.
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
package com.google.j2cl.transpiler.passes;

import static com.google.common.base.Preconditions.checkNotNull;
import static com.google.common.base.Preconditions.checkState;
import static com.google.common.collect.ImmutableList.toImmutableList;
import static com.google.common.collect.ImmutableMap.toImmutableMap;
import static com.google.common.collect.ImmutableSet.toImmutableSet;
import static com.google.j2cl.transpiler.ast.TypeDescriptor.replaceTypeDescriptors;

import com.google.common.collect.ArrayListMultimap;
import com.google.common.collect.ImmutableList;
import com.google.common.collect.ImmutableMap;
import com.google.common.collect.Iterables;
import com.google.common.collect.Maps;
import com.google.common.collect.Multimap;
import com.google.j2cl.transpiler.ast.AbstractRewriter;
import com.google.j2cl.transpiler.ast.AstUtils;
import com.google.j2cl.transpiler.ast.DeclaredTypeDescriptor;
import com.google.j2cl.transpiler.ast.Field;
import com.google.j2cl.transpiler.ast.FieldDescriptor;
import com.google.j2cl.transpiler.ast.Library;
import com.google.j2cl.transpiler.ast.Member;
import com.google.j2cl.transpiler.ast.Method;
import com.google.j2cl.transpiler.ast.MethodCall;
import com.google.j2cl.transpiler.ast.MethodDescriptor;
import com.google.j2cl.transpiler.ast.Type;
import com.google.j2cl.transpiler.ast.TypeDeclaration;
import com.google.j2cl.transpiler.ast.TypeDescriptor;
import com.google.j2cl.transpiler.ast.TypeDescriptor.TypeReplacer;
import com.google.j2cl.transpiler.ast.TypeDescriptors;
import java.util.Collection;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Set;
import java.util.function.Function;
import javax.annotation.Nullable;

/** Optimize AutoValue and AutoBuilder generated classes to reduce their code size. */
public class OptimizeAutoValue extends LibraryNormalizationPass {

  private final boolean enabled;

  public OptimizeAutoValue(boolean enabled) {
    this.enabled = enabled;
  }

  @Override
  public void applyTo(Library library) {
    if (!enabled) {
      return;
    }

    // Note that collecting the types requires traversing the whole library, so the list of types is
    // only recomputed after the type structure is modified.
    ImmutableList<Type> types = library.streamTypes().collect(toImmutableList());
    Set<TypeDeclaration> inlinableTypes =
        types.stream()
            .filter(OptimizeAutoValue::canBeInlinedTo)
            .map(Type::getDeclaration)
            .collect(toImmutableSet());

    Set<TypeDeclaration> inlinedSuperTypes = inlineImplementationTypes(types, inlinableTypes);
    if (inlinedSuperTypes.isEmpty()) {
      // No types were inlined, so there is nothing to rewrite.
      return;
    }

    // Update the related type references in the AST and remove the inlined implementation types.
    rewriteTypeReferences(library, createTypeReplacer(inlinedSuperTypes));

    if (inlinedSuperTypes.stream().anyMatch(AstUtils::isAnnotatedWithAutoValue)) {
      // Re-collect the types because rewriting type references removed the inlined implementation
      // types from the library.
      optimizeAsValueTypes(library.streamTypes().collect(toImmutableList()));
    }
  }

  /**
   * Inlines the implementation types into their supertypes.
   *
   * @param types the list of all types in the library.
   * @param optimizableTypes the set of optimizable types.
   * @return the set of inlined supertypes.
   */
  private static Set<TypeDeclaration> inlineImplementationTypes(
      List<Type> types, Set<TypeDeclaration> optimizableTypes) {
    if (optimizableTypes.isEmpty()) {
      // Return early if there are no optimizable types.
      return optimizableTypes;
    }

    ImmutableMap<TypeDeclaration, Type> superTypeToInlinedType =
        types.stream()
            .filter(t -> optimizableTypes.contains(t.getDeclaration().getSuperTypeDeclaration()))
            // Filter the unlikely empty AutoValue case to avoid handling edge cases.
            .filter(
                t -> !Iterables.isEmpty(ValueTypeOptimizer.getInstanceFields(t.getDeclaration())))
            .collect(
                toImmutableMap(
                    t -> t.getSuperTypeDescriptor().getTypeDeclaration(), Function.identity()));

    // Inline the types.
    types.forEach(type -> {
      Type typeToInline = superTypeToInlinedType.get(type.getDeclaration());
      if (typeToInline != null) {
        inlineMembers(typeToInline, type);
        inlineNestedTypes(typeToInline, type);
        type.setAbstract(typeToInline.isAbstract());
      }
    });

    return superTypeToInlinedType.keySet();
  }

  private static TypeReplacer createTypeReplacer(Set<TypeDeclaration> inlinedSuperTypes) {
    return new TypeReplacer() {
      @Override
      public <T extends TypeDescriptor> T apply(T t) {
        if (t instanceof DeclaredTypeDescriptor declaredTypeDescriptor) {
          TypeDeclaration superType =
              declaredTypeDescriptor.getTypeDeclaration().getSuperTypeDeclaration();
          if (inlinedSuperTypes.contains(superType)) {
            declaredTypeDescriptor =
                declaredTypeDescriptor.isNullable()
                    ? declaredTypeDescriptor.getSuperTypeDescriptor().toNullable()
                    : declaredTypeDescriptor.getSuperTypeDescriptor().toNonNullable();
          }
          // This is safe since replacement can only be DeclaredTypeDescriptor as it is 'final'.
          @SuppressWarnings("unchecked")
          T replacement = (T) declaredTypeDescriptor;
          t = replacement;
        }
        return checkNotNull(t);
      }
    };
  }

  private static boolean canBeInlinedTo(Type type) {
    TypeDeclaration declaration = type.getDeclaration();
    if (AstUtils.isAnnotatedWithAutoBuilder(declaration)) {
      return !type.isInterface()
          // Only inline builders whose only supertype is java.lang.Object. A builder with a
          // superclass or interfaces can contain bridge methods that clash with methods of the
          // generated class, which inlining cannot merge.
          && TypeDescriptors.isJavaLangObject(type.getSuperTypeDescriptor())
          && type.getSuperInterfaceTypeDescriptors().isEmpty()
          && hasTrivialDefaultConstructor(type);
    }
    if (AstUtils.isAnnotatedWithAutoValueBuilder(declaration)) {
      if (!isOptimizableAutoValue(declaration.getEnclosingTypeDeclaration())) {
        // If the enclosing @AutoValue is not optimizable, the builder is also not optimizable.
        return false;
      }
      return hasTrivialDefaultConstructor(type);
    }
    return isOptimizableAutoValue(declaration);
  }

  private static boolean hasTrivialDefaultConstructor(Type type) {
    // Note that @AutoValue.Builder and @AutoBuilder generate a default constructor, so it is only
    // safe to inline the implementation if the user didn't declare a non-empty one.
    // Most complete logic for safety here would be cross-checking all generated constructors
    // against user declared ones, but given the practical constraints of AutoValue/AutoBuilder,
    // checking only this edge case should be good enough.
    Method method = type.getDefaultConstructor();
    if (method == null || method.getBody().getStatements().isEmpty()) {
      return true;
    }

    // Check that the only call is a super call with no arguments.
    // Don't use Method.isEmpty() since it allows supercalls with arguments.
    // TODO(b/578549673): Method.isEmpty() should be updated to check the arguments of the
    // super call.
    MethodCall superCall = AstUtils.getConstructorInvocation(method);
    return method.getBody().getStatements().size() == 1
        && AstUtils.hasSuperCall(method)
        && superCall.getQualifier() == null
        && superCall.getArguments().isEmpty();
  }

  private static boolean isOptimizableAutoValue(TypeDeclaration typeDeclaration) {
    return AstUtils.isAnnotatedWithAutoValue(typeDeclaration)
        // Do not optimize @AutoValue types that have array properties since ValueType does not
        // support array valued @AutoValue property semantics.
        && typeDeclaration.toDescriptor().getPolymorphicMethods().stream()
            .filter(MethodDescriptor::isAbstract)
            .map(MethodDescriptor::getReturnTypeDescriptor)
            .noneMatch(TypeDescriptor::isArray);
  }

  private static void inlineMembers(Type from, Type to) {
    // Delete any extra constructors on the base class, keeping only the visible no-arg
    // constructor. Since @AutoValue, @AutoValue.Builder, and @AutoBuilder classes are abstract
    // and we reject subclasses, these other constructors are never invoked.
    removeExtraConstructors(to);

    // Move all the members to the base class.
    // For @AutoValue, we could also have moved members from all subclasses, however @Memoized
    // methods are overridden and would require more complicated re-writing.

    if (!AstUtils.isAnnotatedWithAutoValue(to.getDeclaration())) {
      // In @AutoValue.Builder and @AutoBuilder, 'from' has a default constructor and optionally a
      // copy constructor. @AutoValue.Builder emits it when toBuilder() is present; @AutoBuilder
      // emits it whenever the built type has a getter for every parameter. All of them call
      // super() and must be retargeted to the builder's superclass directly.
      checkState(from.getDefaultConstructor() != null);
      for (Method constructor : from.getConstructors()) {
        ValueTypeOptimizer.updateSuperCall(constructor, to.getImplicitSuperCallTarget());
      }
    } else {
      // The generated AutoValue implementation class only ever has a single constructor.
      checkState(from.getConstructors().size() == 1 && from.getDefaultConstructor() == null);

      // If the @AutoValue class has no explicit constructor (CreateImplicitConstructors hasn't
      // run yet), retarget the constructor to the superclass directly.
      if (to.getDefaultConstructor() == null) {
        ValueTypeOptimizer.updateSuperCall(
            from.getConstructors().getFirst(), to.getImplicitSuperCallTarget());
      }
    }

    List<Member> movedMembers = from.getMembers();

    // Ensure no static fields, they are not expected and wouldn't be handled properly.
    // TODO(b/193926520): Remove this when we start rewriting enclosing type of fields.
    movedMembers.removeIf(
        m -> {
          if (m.isStatic()) {
            checkState(m.getDescriptor().getName().equals("serialVersionUID"), "Unexpected field");
            return true;
          }
          return false;
        });

    // Mangled names are unique, except for initializer blocks which are skipped. Fail fast if this
    // assumption is not satisfied.
    ImmutableMap<String, Member> movedMembersByMangledName =
        Maps.uniqueIndex(
            Iterables.filter(movedMembers, m -> !m.isInitializerBlock()), Member::getMangledName);

    LinkedHashMap<Member, Member> oldMemberByNewMember = new LinkedHashMap<>();

    to.getMembers()
        .removeIf(
            m -> {
              if (movedMembersByMangledName.containsKey(m.getMangledName())) {
                // We should never end up replacing a non-empty method.
                checkState(!m.isMethod() || ((Method) m).isEmpty(), m);
                oldMemberByNewMember.put(movedMembersByMangledName.get(m.getMangledName()), m);
                return true;
              }
              return false;
            });

    // Update the source positions of the moved members to match the source positions of the
    // members they replace. This ensures that users are brought to the original declaration of
    // member rather than the generated member. We do _not_ update other positions, like the body of
    // a method, as stepping into that code should bring you to the generated code.
    movedMembers.replaceAll(
        m -> {
          Member oldMember = oldMemberByNewMember.get(m);
          if (oldMember == null) {
            return m;
          }
          return switch (m) {
            case Method newMethod ->
                newMethod.toBuilder().setSourcePosition(oldMember.getSourcePosition()).build();
            case Field newField ->
                newField.toBuilder().setSourcePosition(oldMember.getSourcePosition()).build();
            default -> m;
          };
        });

    to.addMembers(movedMembers);
  }

  private static void removeExtraConstructors(Type type) {
    Method defaultCtor = type.getDefaultConstructor();
    if (defaultCtor == null) {
      return;
    }

    checkState(
        !AstUtils.hasThisCall(defaultCtor),
        "Inlinable @AutoValue/@AutoBuilder types cannot have a no-arg constructor delegating"
            + " via this(...).");

    type.getMembers().removeIf(m -> m.isConstructor() && m != defaultCtor);
  }

  private static void inlineNestedTypes(Type from, Type to) {
    // Move all the directly nested types to the base class.
    from.getTypes().forEach(to::addType);
    from.getTypes().clear();
  }

  private static void rewriteTypeReferences(Library library, TypeReplacer fn) {
    // The same (interned) descriptors are referenced from many places in the AST, so memoize the
    // rewrites to process each distinct descriptor only once. Note that rewriting a descriptor
    // depends only on the descriptor itself.
    var rewrittenTypeDescriptors = new IdentityHashMap<TypeDescriptor, TypeDescriptor>();
    var rewrittenMethodDescriptors = new IdentityHashMap<MethodDescriptor, MethodDescriptor>();
    var rewrittenFieldDescriptors = new IdentityHashMap<FieldDescriptor, FieldDescriptor>();

    library.accept(
        new AbstractRewriter() {

          @Nullable
          @Override
          public Type rewriteType(Type type) {
            if (type.getTypeDescriptor() != fn.apply(type.getTypeDescriptor())) {
              // Type is replaced; we can remove it.
              return null;
            }

            type.setSuperTypeDescriptor(replaceTypeDescriptors(type.getSuperTypeDescriptor(), fn));

            // We should also re-write the Type#getDeclaration however since we cannot re-write
            // variables in the declaration and super type is already rewritten there is no
            // value left.

            return type;
          }

          @Override
          public TypeDescriptor rewriteTypeDescriptor(TypeDescriptor typeDescriptor) {
            return rewrittenTypeDescriptors.computeIfAbsent(
                typeDescriptor, t -> replaceTypeDescriptors(t, fn));
          }

          @Override
          public TypeDeclaration rewriteTypeDeclaration(TypeDeclaration typeDeclaration) {
            return replaceTypeDescriptors(typeDeclaration.toDescriptor(), fn).getTypeDeclaration();
          }

          @Override
          public MethodDescriptor rewriteMethodDescriptor(MethodDescriptor descriptor) {
            return rewrittenMethodDescriptors.computeIfAbsent(
                descriptor, this::rewriteMethodDescriptorUncached);
          }

          private MethodDescriptor rewriteMethodDescriptorUncached(MethodDescriptor descriptor) {
            return descriptor.transform(builder -> {
              DeclaredTypeDescriptor newEnclosingTypeDescriptor =
                  replaceTypeDescriptors(builder.getEnclosingTypeDescriptor(), fn);
              if (!newEnclosingTypeDescriptor.equals(builder.getEnclosingTypeDescriptor())) {
                // When a method moves from one class to another, preserve its original
                // JsInfo. This is needed both to retain JsMember status (which might no
                // longer be inferred from overrides in the new class) and to prevent
                // non-JsMember methods from being incorrectly promoted to implicit
                // JsMembers when inlined into a @JsType class (e.g. @JsIgnore-d methods
                // whose generated implementations lack the annotation).
                builder.setOriginalJsInfo(descriptor.getJsInfo());
              }
              builder
                  .setEnclosingTypeDescriptor(newEnclosingTypeDescriptor)
                  .setReturnTypeDescriptor(
                      replaceTypeDescriptors(builder.getReturnTypeDescriptor(), fn))
                  .updateParameterTypeDescriptors(
                      replaceTypeDescriptors(builder.getParameterTypeDescriptors(), fn));
            });
          }

          @Override
          public FieldDescriptor rewriteFieldDescriptor(FieldDescriptor descriptor) {
            return rewrittenFieldDescriptors.computeIfAbsent(
                descriptor, this::rewriteFieldDescriptorUncached);
          }

          private FieldDescriptor rewriteFieldDescriptorUncached(FieldDescriptor descriptor) {
            // Note that we are not re-writing enclosing type to preserve the mangling to avoid
            // potential name collisions.
            // TODO(b/193926520): Add getManglingDescriptor concept similar to MethodDescriptor so
            // that we can set an origin of FieldDescriptor to preserve its mangled name. This will
            // let us set correct enclosing type while preserving mangled names.
            return descriptor.transform(builder ->
                builder.setTypeDescriptor(replaceTypeDescriptors(builder.getTypeDescriptor(), fn)));
          }
        });
  }

  private void optimizeAsValueTypes(List<Type> types) {
    // Note that AutoValue classes can have multiple subtypes due the way AutoValue extensions work.
    Multimap<TypeDeclaration, Type> autoValueToSubTypes = ArrayListMultimap.create();
    types.forEach(t -> {
      TypeDeclaration autoValue = getAutoValueParent(t.getDeclaration().getSuperTypeDeclaration());
      if (autoValue != null) {
        autoValueToSubTypes.put(autoValue, t);
      }
    });

    Multimap<TypeDeclaration, FieldDescriptor> autoValueToExcludedFields =
        types.stream()
            .map(Type::getDeclaration)
            .filter(AstUtils::isAnnotatedWithAutoValue)
            .map(t -> getAutoValueExcludedFields(t, autoValueToSubTypes.get(t)))
            .collect(ArrayListMultimap::create, Multimap::putAll, Multimap::putAll);

    types.stream()
        .filter(t -> AstUtils.isAnnotatedWithAutoValue(t.getDeclaration()))
        .forEach(autoValue ->
            ValueTypeOptimizer.optimizeAsValueType(
                autoValue,
                removeJavaLangObjectMethods(autoValue),
                autoValueToExcludedFields.get(autoValue.getDeclaration())));
  }

  @Nullable
  private static TypeDeclaration getAutoValueParent(TypeDeclaration type) {
    return type == null
        ? null
        : AstUtils.isAnnotatedWithAutoValue(type)
            ? type
            : getAutoValueParent(type.getSuperTypeDeclaration());
  }

  private static Multimap<TypeDeclaration, FieldDescriptor> getAutoValueExcludedFields(
      TypeDeclaration type, Collection<Type> subtypes) {
    ArrayListMultimap<TypeDeclaration, FieldDescriptor> excludedFields = ArrayListMultimap.create();

    // None of the user declared fields in AutoValue and its parents are included in AutoValue
    // generated equals/hashCode/toString.
    if (AstUtils.isAnnotatedWithAutoValue(type)) {
      excludedFields.putAll(type, ValueTypeOptimizer.getAllInstanceFields(type));
    }

    // Fields declared in subclasses of AutoValue impl (i.e. code generated by extensions) are also
    // not included in calculations.
    subtypes.stream()
        .map(Type::getDeclaration)
        // Skip the AutoValue impl.
        .filter(t -> !AstUtils.isAnnotatedWithAutoValue(t.getSuperTypeDeclaration()))
        .forEach(t -> excludedFields.putAll(type, ValueTypeOptimizer.getInstanceFields(t)));

    return excludedFields;
  }

  /**
   * @return mask summarizes the removed methods.
   */
  private static int removeJavaLangObjectMethods(Type type) {
    Set<Method> generatedObjectMethods = new HashSet<>();
    int mask = 0;
    for (Method method : type.getMethods()) {
      if (!method.getDescriptor().isOrOverridesJavaLangObjectMethod()) {
        continue;
      }

      // Skip Object methods that are provided by user. We know such methods since they exist in the
      // type descriptor while others will not as their origin is the generated class.
      if (type.getTypeDescriptor()
          .getDeclaredMemberDescriptors()
          .contains(method.getDescriptor())) {
        continue;
      }

      mask |= ValueTypeOptimizer.getMethodMask(method.getDescriptor());

      generatedObjectMethods.add(method);
    }

    type.getMembers().removeAll(generatedObjectMethods);

    return mask;
  }
}
