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
import static com.google.common.base.Preconditions.checkState;
import static com.google.common.collect.ImmutableList.toImmutableList;
import static com.google.common.collect.ImmutableSet.toImmutableSet;
import static com.google.j2cl.transpiler.ast.AstUtils.VERIFY_AST;
import static com.google.j2cl.transpiler.ast.TypeDescriptors.isJavaLangObject;
import static java.util.function.Predicate.not;
import static java.util.stream.Collectors.joining;

import com.google.auto.value.AutoValue;
import com.google.auto.value.extension.memoized.Memoized;
import com.google.common.base.Predicates;
import com.google.common.collect.ImmutableList;
import com.google.common.collect.ImmutableMap;
import com.google.common.collect.ImmutableSet;
import com.google.common.collect.Iterables;
import com.google.common.collect.Streams;
import com.google.errorprone.annotations.CanIgnoreReturnValue;
import com.google.j2cl.common.ThreadLocalInterner;
import com.google.j2cl.common.visitor.Processor;
import com.google.j2cl.common.visitor.Visitable;
import com.google.j2cl.transpiler.ast.FieldDescriptor.FieldOrigin;
import com.google.j2cl.transpiler.ast.TypeDeclaration.SourceLanguage;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.Predicate;
import java.util.stream.Stream;
import javax.annotation.Nullable;

/** A reference to a method. */
@Visitable
@AutoValue
public abstract class MethodDescriptor extends MemberDescriptor {
  /** A method parameter descriptor */
  @AutoValue
  public abstract static class ParameterDescriptor implements HasName, HasAnnotations {

    public abstract TypeDescriptor getTypeDescriptor();

    @Override
    public abstract String getName();

    public abstract boolean isVarargs();

    @Override
    public abstract ImmutableList<Annotation> getAnnotations();

    public abstract boolean isOptional();

    @Memoized
    public boolean isJsOptional() {
      return JsInteropAstUtils.isJsOptional(this);
    }

    @Memoized
    public ParameterDescriptor toRawParameterDescriptor() {
      return toBuilder().setTypeDescriptor(getTypeDescriptor().toRawTypeDescriptor()).build();
    }

    public abstract Builder toBuilder();

    /** Creates a non-varargs, non-optional parameter descriptor with the given name and type. */
    public static ParameterDescriptor create(String name, TypeDescriptor typeDescriptor) {
      return builder().setName(name).setTypeDescriptor(typeDescriptor).build();
    }

    public static Builder builder() {
      return new AutoValue_MethodDescriptor_ParameterDescriptor.Builder()
          .setVarargs(false)
          .setAnnotations(ImmutableList.of())
          .setOptional(false);
    }

    /** A Builder for ParameterDescriptor. */
    @AutoValue.Builder
    public abstract static class Builder {
      public abstract Builder setTypeDescriptor(TypeDescriptor typeDescriptor);

      public abstract Builder setName(String name);

      public abstract Builder setVarargs(boolean isVarargs);

      abstract boolean isVarargs();

      public abstract Builder setAnnotations(List<Annotation> annotations);

      public abstract Builder setOptional(boolean isOptional);

      abstract boolean isOptional();

      abstract ParameterDescriptor autoBuild();

      @SuppressWarnings("ReferenceEquality")
      public ParameterDescriptor build() {
        ParameterDescriptor parameterDescriptor = autoBuild();
        ParameterDescriptor internedParameterDescriptor = interner.intern(parameterDescriptor);
        if (VERIFY_AST && internedParameterDescriptor == parameterDescriptor) {
          checkState(
              !isOptional() || !isVarargs(), "Parameters cannot be both varargs and optional");
          // TODO(b/447378957): we need to think through the implications of something being both
          //  optional and explicitly JsOptional. For now we'll prevent frontends from getting us
          //  into that state.
          checkState(
              !isOptional() || !parameterDescriptor.isJsOptional(),
              "Parameters cannot be both optional and JsOptional");
        }
        return internedParameterDescriptor;
      }

      private static final ThreadLocalInterner<ParameterDescriptor> interner =
          new ThreadLocalInterner<>();
    }
  }

  /** Whether the method originated in source code or was synthesized by a pass */
  public enum MethodOrigin implements MemberDescriptor.Origin {
    SOURCE,
    KOTLIN_PROPERTY_ACCESSOR,
    IMPLICIT_ENUM_METHOD,
    SYNTHETIC_FACTORY_FOR_CONSTRUCTOR("<synthetic: ctor_create>"),
    SYNTHETIC_NOOP_JAVASCRIPT_CONSTRUCTOR("<synthetic: ctor_js>", Visibility.PROTECTED),
    SYNTHETIC_CTOR_FOR_CONSTRUCTOR("<init>"),
    SYNTHETIC_CLASS_INITIALIZER("<clinit>"),
    SYNTHETIC_INSTANCE_INITIALIZER("<init>", Visibility.PRIVATE),
    SYNTHETIC_PROPERTY_SETTER("<synthetic: setter>"),
    SYNTHETIC_PROPERTY_GETTER("<synthetic: getter>"),
    SYNTHETIC_ADAPT_LAMBDA("<synthetic: adapt_lambda>"),
    SYNTHETIC_LAMBDA_ADAPTOR_CONSTRUCTOR("<synthetic: lambda_adaptor_ctor>"),
    SYNTHETIC_CLASS_GETTER,
    SYNTHETIC_CLASS_LITERAL_GETTER,
    SYNTHETIC_STRING_LITERAL_GETTER,
    SYNTHETIC_SYSTEM_PROPERTY_GETTER_OPTIONAL,
    SYNTHETIC_SYSTEM_PROPERTY_GETTER_REQUIRED,
    SYNTHETIC_INSTANCE_OF_SUPPORT_METHOD,
    SYNTHETIC_METHOD, // Catch all for synthetic methods that don't need further identification.
    GENERALIZING_BRIDGE, // Bridges a more general signature to a more specific one.
    SPECIALIZING_BRIDGE, // Bridges a more specific signature to a more general one.
    DEFAULT_METHOD_BRIDGE, // Bridges to a default method interface.
    ABSTRACT_STUB, // Abstract override stub of an abstract super type method.
    ACCIDENTAL_OVERRIDE, // Synthetic descriptor for an accidental override of interface methods.
    // Wasm JsInterop bridges.
    WASM_ENTRY_POINT_BRIDGE,
    WASM_JS_METHOD_EXPORT_BRIDGE,
    WASM_JS_CONSTRUCTOR_EXPORT_BRIDGE,
    WASM_JS_GETTER_EXPORT_BRIDGE,
    WASM_JS_SETTER_EXPORT_BRIDGE,
    WASM_JS_FUNCTION_EXPORT_BRIDGE,
    WASM_JS_NATIVE_IMPORT_REDECLARATION,
    ;

    private final String stackTraceFrameName;
    private final Visibility overriddenJsVisibility;

    MethodOrigin() {
      this(null);
    }

    MethodOrigin(String stackTraceFrameName) {
      this(stackTraceFrameName, Visibility.PUBLIC);
    }

    MethodOrigin(String stackTraceFrameName, Visibility overriddenJsVisibility) {
      this.stackTraceFrameName = stackTraceFrameName;
      this.overriddenJsVisibility = overriddenJsVisibility;
    }

    public String getName() {
      return stackTraceFrameName;
    }

    @Override
    public String getPrefix() {
      return switch (this) {
        // User written methods and bridges need to be mangled the same way.
        case SOURCE,
            KOTLIN_PROPERTY_ACCESSOR,
            IMPLICIT_ENUM_METHOD,
            SYNTHETIC_METHOD,
            GENERALIZING_BRIDGE,
            SPECIALIZING_BRIDGE,
            DEFAULT_METHOD_BRIDGE,
            ABSTRACT_STUB,
            ACCIDENTAL_OVERRIDE ->
            "m_";

        // Getters and setters need to be mangled as fields.
        case SYNTHETIC_SYSTEM_PROPERTY_GETTER_REQUIRED, SYNTHETIC_SYSTEM_PROPERTY_GETTER_OPTIONAL ->
            // Synthetic property getters use the name of the property as the name of the method
            // hence they don't start with "$" and the prefix needs to be added here.
            "$";

        case SYNTHETIC_PROPERTY_SETTER, SYNTHETIC_PROPERTY_GETTER -> FieldOrigin.SOURCE.getPrefix();

        case WASM_ENTRY_POINT_BRIDGE -> "entry_point_";

        case WASM_JS_NATIVE_IMPORT_REDECLARATION -> "js_import_";

        case WASM_JS_METHOD_EXPORT_BRIDGE,
            WASM_JS_CONSTRUCTOR_EXPORT_BRIDGE,
            WASM_JS_FUNCTION_EXPORT_BRIDGE ->
            "js_export_";

        case WASM_JS_GETTER_EXPORT_BRIDGE -> "js_export_get_";

        case WASM_JS_SETTER_EXPORT_BRIDGE -> "js_export_set_";

        // Don't prefix the rest, they all start with "$"
        default -> "";
      };
    }

    @Override
    public boolean isSyntheticInstanceOfSupportMember() {
      return this == SYNTHETIC_INSTANCE_OF_SUPPORT_METHOD;
    }

    @Override
    public boolean isSynthetic() {
      return switch (this) {
        case SOURCE,
            KOTLIN_PROPERTY_ACCESSOR,
            IMPLICIT_ENUM_METHOD,
            WASM_JS_NATIVE_IMPORT_REDECLARATION ->
            false;
        default -> true;
      };
    }

    public boolean isOnceMethod() {
      return switch (this) {
        case SYNTHETIC_CLASS_INITIALIZER,
            SYNTHETIC_CLASS_LITERAL_GETTER,
            SYNTHETIC_STRING_LITERAL_GETTER,
            SYNTHETIC_SYSTEM_PROPERTY_GETTER_OPTIONAL,
            SYNTHETIC_SYSTEM_PROPERTY_GETTER_REQUIRED ->
            true;
        default -> false;
      };
    }

    public boolean isSystemGetPropertyGetter() {
      return switch (this) {
        case SYNTHETIC_SYSTEM_PROPERTY_GETTER_OPTIONAL, SYNTHETIC_SYSTEM_PROPERTY_GETTER_REQUIRED ->
            true;
        default -> false;
      };
    }

    public boolean isRequiredSystemGetPropertyGetter() {
      return this == SYNTHETIC_SYSTEM_PROPERTY_GETTER_REQUIRED;
    }

    /**
     * True if the method is a bridge generated, as part of a JS prototype for an exported type, for
     * access from JavaScript.
     */
    public boolean isWasmJsExport() {
      return switch (this) {
        case WASM_JS_METHOD_EXPORT_BRIDGE,
            WASM_JS_CONSTRUCTOR_EXPORT_BRIDGE,
            WASM_JS_GETTER_EXPORT_BRIDGE,
            WASM_JS_SETTER_EXPORT_BRIDGE ->
            true;
        default -> false;
      };
    }

    public boolean isWasmEntryPoint() {
      return this == WASM_ENTRY_POINT_BRIDGE;
    }

    public boolean isWasmJsFunctionExport() {
      return this == WASM_JS_FUNCTION_EXPORT_BRIDGE;
    }

    /**
     * Returns true if the method is a Wasm JsInterop boundary method created for a method (its
     * bridge target) to cross the Wasm/JS boundary, i.e. an entry point or export bridge that
     * forwards to it or the import redeclaration that calls the JavaScript member described by a
     * native method. Field getter and setter export bridges have the synthetic property accessor of
     * the field as their bridge target.
     *
     * <p>Boundary methods do not take the place of their bridge target and have no bridge origin.
     *
     * <p>The parameter and return types of boundary methods might be replaced by WasmExtern, which
     * could make the signatures of different boundary methods collide, so their names are derived
     * from the name of their bridge target instead.
     */
    @Override
    public boolean isWasmBoundaryMethod() {
      return switch (this) {
        case WASM_ENTRY_POINT_BRIDGE,
            WASM_JS_METHOD_EXPORT_BRIDGE,
            WASM_JS_CONSTRUCTOR_EXPORT_BRIDGE,
            WASM_JS_GETTER_EXPORT_BRIDGE,
            WASM_JS_SETTER_EXPORT_BRIDGE,
            WASM_JS_FUNCTION_EXPORT_BRIDGE,
            WASM_JS_NATIVE_IMPORT_REDECLARATION ->
            true;
        default -> false;
      };
    }
  }

  public static final String CONSTRUCTOR_METHOD_NAME = "<init>";
  public static final String CTOR_METHOD_PREFIX = "$ctor";
  public static final String CREATE_METHOD_NAME = "$create";
  public static final String VALUE_OF_METHOD_NAME = "valueOf"; // Boxed type valueOf() method.

  static final String INIT_METHOD_NAME = "$init";
  static final String CLINIT_METHOD_NAME = "$clinit";
  static final String IS_INSTANCE_METHOD_NAME = "$isInstance";
  static final String MARK_IMPLEMENTOR_METHOD_NAME = "$markImplementor";
  static final String LOAD_MODULES_METHOD_NAME = "$loadModules";
  static final String COPY_METHOD_NAME = "$copy";
  static final String GET_CLASS_IMPL_METHOD_NAME = "$getClassImpl";

  public static String buildMethodSignature(
      String name, TypeDescriptor... parameterTypeDescriptors) {
    return buildMethodSignature(name, Arrays.asList(parameterTypeDescriptors), false);
  }

  private static String buildMethodSignature(
      String name, List<TypeDescriptor> parameterTypeDescriptors, boolean isSuspendFunction) {
    String signature =
        name
            + parameterTypeDescriptors.stream()
                .map(MethodDescriptor::getSignatureStringForParameter)
                .collect(joining(",", "(", ")"));
    if (isSuspendFunction) {
      // Suspend functions are considered to have separate namespace so a suffix is added to
      // differentiate them from regular functions
      signature += "#suspend";
    }
    return signature;
  }

  private static String getSignatureStringForParameter(TypeDescriptor typeDescriptor) {
    if (typeDescriptor instanceof DeclaredTypeDescriptor descriptor) {
      return descriptor.getQualifiedBinaryName();
    }
    if (typeDescriptor instanceof PrimitiveTypeDescriptor descriptor) {
      return descriptor.getSimpleSourceName();
    }
    if (typeDescriptor instanceof ArrayTypeDescriptor descriptor) {
      return getSignatureStringForParameter(descriptor.getComponentTypeDescriptor()) + "[]";
    }
    return getSignatureStringForParameter(typeDescriptor.toRawTypeDescriptor());
  }

  @Nullable
  abstract JsInfo getOriginalJsInfoInternal();

  @Memoized
  @Override
  public JsInfo getOriginalJsInfo() {
    return JsInteropAstUtils.getOriginalJsInfo(this, getOriginalJsInfoInternal());
  }

  public abstract boolean isAbstract();

  public abstract boolean isSynchronized();

  @Override
  public abstract boolean isConstructor();

  public boolean isVarargs() {
    return getParameterDescriptors().stream().anyMatch(ParameterDescriptor::isVarargs);
  }

  @Override
  public abstract boolean isDefaultMethod();

  @Override
  public boolean isLocalFunction() {
    return getEnclosingMethodDescriptor() != null;
  }

  /** Return true if the underlying method represent a Kotlin suspend function. */
  public abstract boolean isSuspendFunction();

  public abstract boolean isRecordComponentAccessor();

  public boolean isBridge() {
    return getBridgeOrigin() != null;
  }

  /**
   * A generalizing bridge is a bridge from a supertype method that is overridden in a subtype and
   * the parameters of the implementation have been specialized.
   *
   * <p>An example of this situation is:
   *
   * <pre>{@code
   * class AbstractList<T> {
   *   void add(T t) {}
   * }
   *
   * class StringList extends AbstractList<String> {
   *  // add(String) here specializes AbstractList.add(Object), needing a bridge from add(Object) to
   *  // add(String). Such a bridge is a generalizing bridge.
   *   void add(String s) {}
   * }
   * }</pre>
   */
  public boolean isGeneralizingBridge() {
    return getOrigin() == MethodOrigin.GENERALIZING_BRIDGE;
  }

  /**
   * A specializing bridge is a bridge from a supertype method that is overridden at a subtype and
   * the parameters of the implementation are more general than those of the method that overrides
   * it.
   *
   * <p>An example of this situation is:
   *
   * <pre>{@code
   * class AbstractList<T> {
   *   void add(T t) {}
   * }
   *
   * interface StringList {
   *   void add(String s) {}
   * }
   *
   * class StringListImpl extends AbstractStringList<String> implements StringList {
   *  // Since StringListImpl does not override AbstractStringList.add(Object) with an
   *  // implementation, there is an implicit override of StringList.add(String) by
   *  // AbstractStringList.add(Object) at this type.
   *  // Since the actual implementation, i.e. AbstractStringList.add(Object) has a more general
   *  // than required by the override in StringList, a specializing bridge from add(String) to
   *  // add(Object) will be created in MyStringImpl.
   * }
   * }</pre>
   */
  public boolean isSpecializingBridge() {
    return getOrigin() == MethodOrigin.SPECIALIZING_BRIDGE;
  }

  /** Returns true if the method descriptor is an abstract stub. */
  public boolean isAbstractStub() {
    return getOrigin() == MethodOrigin.ABSTRACT_STUB;
  }

  public boolean isDefaultMethodBridge() {
    return getOrigin() == MethodOrigin.DEFAULT_METHOD_BRIDGE;
  }

  public boolean isAccidentalOverride() {
    return getOrigin() == MethodOrigin.ACCIDENTAL_OVERRIDE;
  }

  /** Returns {@code true} if the method has no side effects. */
  @Memoized
  public boolean isSideEffectFree() {
    // Custom $isInstance methods are not guaranteed to be side-effect-free as they  execute
    // arbitrary user code, but they are expected to behave like `instanceof` which should have no
    // side effects in Java.
    return isCustomIsInstanceMethod()
        || hasAnnotation("javaemul.internal.annotations.HasNoSideEffects");
  }

  /** Returns true if the bridge was build with {@code candidateTarget} as its target. */
  boolean isBridgeTarget(MethodDescriptor candidateTarget) {
    MethodDescriptor method = getBridgeTarget();
    return method != null
        && method.getDeclarationDescriptor().equals(candidateTarget.getDeclarationDescriptor());
  }

  /**
   * Returns true if the method is effectively final.
   *
   * <p>This is a conservative property: if true, the method is effectively final, but if it returns
   * false the method may or may not be effectively final. A class that can be extended but is never
   * extended is effectively final, but that requires a deeper analysis.
   */
  public boolean isEffectivelyFinal() {
    return isFinal()
        || getVisibility().isPrivate()
        || getEnclosingTypeDescriptor().isFinal()
        || getEnclosingTypeDescriptor().isAnonymous();
  }

  /** Returns the enclosing method descriptor if the descriptor represents a local function. */
  @Nullable
  public abstract MethodDescriptor getEnclosingMethodDescriptor();

  public abstract ImmutableList<ParameterDescriptor> getParameterDescriptors();

  public abstract TypeDescriptor getReturnTypeDescriptor();

  public abstract ImmutableList<TypeDescriptor> getThrownTypeDescriptors();

  /** Type parameters declared in the method. */
  public abstract ImmutableList<TypeVariable> getTypeParameterTypeDescriptors();

  public abstract ImmutableList<TypeDescriptor> getTypeArgumentTypeDescriptors();

  @Memoized
  public ImmutableList<TypeDescriptor> getParameterTypeDescriptors() {
    return getParameterDescriptors().stream()
        .map(ParameterDescriptor::getTypeDescriptor)
        .collect(toImmutableList());
  }

  @Override
  public abstract MethodOrigin getOrigin();

  /**
   * The source method that causes a bridge to be created.
   *
   * <p>This could be a default method declaration on an interface, or a method in a supertype that
   * will be specialized.
   */
  @Nullable
  public abstract MethodDescriptor getBridgeOrigin();

  /**
   * The actual source method that will be overriding this bridge.
   *
   * <p>This is the method that bridge will be forwarding to. For Wasm JsInterop boundary methods it
   * is the method they were created for (see MethodOrigin#isWasmBoundaryMethod).
   */
  @Nullable
  public abstract MethodDescriptor getBridgeTarget();

  /**
   * The name of the method for override resolution when Kotlin renames a member (e.g. a
   * {@code @JvmRecord} property accessor overriding a supertype property getter).
   */
  @Nullable
  abstract String getKotlinOverrideName();

  /**
   * Returns the descriptor of the method declaration. A method descriptor might describe a
   * specialized version of a method, e.g.
   *
   * <p>
   *
   * <pre>{@code
   *   class A<T> {
   *     void m(T t);  // Method declaration described as m(T).
   *   }
   *
   *   // Method call with a method descriptor for m(String) that has the method descriptor
   *   // for m(T) as its declaration.
   *   new A<String>().m("Hi");
   * <p>
   * }</pre>
   */
  @Override
  public MethodDescriptor getDeclarationDescriptor() {
    return getDeclarationDescriptorOrNullIfSelf() == null
        ? this
        : getDeclarationDescriptorOrNullIfSelf();
  }

  @Nullable
  // A method declaration can be itself but AutoValue does not allow for a property to be a
  // reference to the value object being created, so we use a backing nullable property where null
  // encodes a self reference for AutoValue purposes and provide the accessor above to hide
  // the details.
  abstract MethodDescriptor getDeclarationDescriptorOrNullIfSelf();

  @Override
  @Memoized
  public MethodDescriptor toRawMemberDescriptor() {
    return toBuilder()
        .setEnclosingTypeDescriptor(getEnclosingTypeDescriptor().toRawTypeDescriptor())
        .setTypeParameterTypeDescriptors(ImmutableList.of())
        .setTypeArgumentTypeDescriptors(ImmutableList.of())
        .setReturnTypeDescriptor(getReturnTypeDescriptor().toRawTypeDescriptor())
        .setParameterDescriptors(
            getParameterDescriptors().stream()
                .map(ParameterDescriptor::toRawParameterDescriptor)
                .collect(toImmutableList()))
        .setDeclarationDescriptor(getDeclarationDescriptor())
        .build();
  }

  /** Removes the type parameters declared in the method. */
  @Memoized
  public MethodDescriptor withoutTypeParameters() {

    Set<TypeVariable> typeParameters = new HashSet<>(getTypeParameterTypeDescriptors());
    return specializeTypeVariables(p ->
            typeParameters.contains(p)
                ? TypeVariable.createWildcardWithUpperBound(p.getUpperBoundTypeDescriptor())
                : p)
        .toBuilder()
        .setDeclarationDescriptor(
            isDeclaration() ? null : getDeclarationDescriptor().withoutTypeParameters())
        .setTypeParameterTypeDescriptors(ImmutableList.of())
        .setTypeArgumentTypeDescriptors(ImmutableList.of())
        .build();
  }

  @Override
  @Memoized
  public boolean isJsAsync() {
    return JsInteropAstUtils.isJsAsync(this);
  }

  @Override
  public boolean isJsProperty() {
    return isJsPropertySetter() || isJsPropertyGetter();
  }

  /**
   * Returns {@code true} if the method has a JsFunction calling contract in JavaScript.
   *
   * <p>Note that the Java overriding method in the JsFunction implementation class may or may not
   * be a JsFunction. It is only a JsFunction if it wouldn't need a bridge.
   */
  @Override
  @Memoized
  public boolean isJsFunction() {
    if (!isDeclaration()) {
      return getDeclarationDescriptor().isJsFunction();
    }

    DeclaredTypeDescriptor enclosingType = getEnclosingTypeDescriptor();
    if (enclosingType.isJsFunctionInterface()) {
      MethodDescriptor singleAbstractMethod = enclosingType.getSingleAbstractMethodDescriptor();
      return singleAbstractMethod != null
          && this == singleAbstractMethod.getDeclarationDescriptor();
    }

    return enclosingType.isJsFunctionImplementation()
        && getJsOverriddenMethodDescriptors().stream().anyMatch(MethodDescriptor::isJsFunction);
  }

  @Memoized
  public boolean isOrOverridesJsFunction() {
    return isJsFunction()
        || getJavaOverriddenMethodDescriptors().stream().anyMatch(MethodDescriptor::isJsFunction);
  }

  /** Returns true if it is a vararg method that can be referenced by JavaScript side. */
  public boolean isJsMethodVarargs() {
    return isVarargs() && (isJsMember() || isJsFunction());
  }

  @Override
  public boolean isInstanceMember() {
    return !isStatic() && !isConstructor() && !isLocalFunction();
  }

  /** Whether the method does dynamic dispatch and can be overridden. */
  public boolean isPolymorphic() {
    return isInstanceMember() && !getVisibility().isPrivate();
  }

  @Override
  public boolean isMethod() {
    return true;
  }

  /** Compute the KtInfo of the function by traversing its overriding chain. */
  @Override
  @Memoized
  public J2ktInfo getJ2ktInfo() {
    if (getAbiDescriptor() != this) {
      return getAbiDescriptor().getJ2ktInfo();
    }

    J2ktInfo j2ktInfo = getDeclarationDescriptor().getOriginalJ2ktInfo();

    for (MethodDescriptor overriddenMethodDescriptor : getJavaOverriddenMethodDescriptors()) {
      J2ktInfo overriddenJ2ktInfo =
          overriddenMethodDescriptor.getDeclarationDescriptor().getOriginalJ2ktInfo();
      j2ktInfo =
          J2ktInfo.builder()
              .setProperty(j2ktInfo.isProperty() || overriddenJ2ktInfo.isProperty())
              .setName(
                  j2ktInfo.getName() == null ? overriddenJ2ktInfo.getName() : j2ktInfo.getName())
              .build();
    }

    return j2ktInfo;
  }

  @Override
  public JsInfo getDeclarationJsInfo() {
    // The original JsInfo for a record component is present only in the corresponding field.
    JsInfo inheritedRecordAccessorJsInfo = getInheritedRecordAccessorJsInfo();
    return inheritedRecordAccessorJsInfo != null
        ? inheritedRecordAccessorJsInfo
        : getOriginalJsInfo();
  }

  /** Compute the JsInfo of the function by traversing its overriding chain. */
  @Override
  @Memoized
  public JsInfo getJsInfo() {
    if (getAbiDescriptor() != this) {
      return getAbiDescriptor().getJsInfo();
    }

    checkState(isDeclaration());
    JsInfo declarationJsInfo = getDeclarationJsInfo();

    // Make the implicit constructor of an anonymous class extending a JsType with JsConstructor
    // automatically a JsConstructor.
    if (getEnclosingTypeDescriptor().getTypeDeclaration().isAnonymous()
        && isConstructor()
        && getEnclosingTypeDescriptor().getSuperTypeDescriptor().hasJsConstructor()) {
      return declarationJsInfo.toBuilder().setJsMemberType(JsMemberType.CONSTRUCTOR).build();
    }

    // The original JsInfo for a record component is present only in the corresponding field.
    JsInfo inheritedRecordAccessorJsInfo = getInheritedRecordAccessorJsInfo();
    if (inheritedRecordAccessorJsInfo != null) {
      declarationJsInfo = inheritedRecordAccessorJsInfo;
    }

    if (declarationJsInfo.isJsOverlay()
        || declarationJsInfo.getJsName() != null
        || declarationJsInfo.getJsNamespace() != null) {
      // Do not examine overridden methods if the method is marked as JsOverlay or it has a JsMember
      // annotation that customizes the name.
      return declarationJsInfo;
    }

    boolean hasExplicitJsMemberAnnotation = declarationJsInfo.getHasJsMemberAnnotation();
    JsInfo defaultJsInfo = declarationJsInfo;

    for (MethodDescriptor overriddenMethodDescriptor : getJavaOverriddenMethodDescriptors()) {
      if (!isNative() && !canInheritsJsInfoFrom(overriddenMethodDescriptor)) {
        // Only propagate the JsInfo from methods with the same signature.
        continue;
      }

      JsInfo inheritedJsInfo = overriddenMethodDescriptor.getOriginalJsInfo();

      if (inheritedJsInfo.getJsMemberType() == JsMemberType.NONE) {
        continue;
      }

      if (hasExplicitJsMemberAnnotation
          && declarationJsInfo.getJsMemberType() != inheritedJsInfo.getJsMemberType()) {
        // If they are inconsistent preserve the explicit annotation on the member so that the
        // restriction checker can report the error.
        continue;
      }

      if (inheritedJsInfo.getJsName() != null) {
        // Found an overridden method of the same JsMember type one that customizes the name, done.
        // If there are any conflicts with other overrides they will be reported by
        // JsInteropRestrictionsChecker.
        return inheritedJsInfo;
      }

      if (defaultJsInfo == declarationJsInfo && !hasExplicitJsMemberAnnotation) {
        // The original method does not have a JsMember annotation and traversing the list of
        // overridden methods we found the first that has an explicit JsMember annotation.
        // Keep it as the one to be used if none is found that customizes the name.
        // This allows to "inherit" the JsMember type from the override.
        defaultJsInfo = inheritedJsInfo;
      }
    }

    if (!isNative()
        && getJavaOverriddenMethodDescriptors().stream()
            .filter(MethodDescriptor::isJsMember)
            .anyMatch(Predicates.not(this::canInheritsJsInfoFrom))) {
      // This is a Java override of a method that does not have the same signature and its
      // JsMethod annotation does not specify a name; in this case the method will not be considered
      // a JsMethod but instead it will be the target of a JsMethod bridge.
      return JsInfo.NONE;
    }

    return defaultJsInfo.toBuilder()
        .setHasJsMemberAnnotation(hasExplicitJsMemberAnnotation)
        .build();
  }

  // Memoized since it is relatively expensive to compute and some passes look it up for every
  // method call, e.g. to find the calls to `await` and `yield`.
  @Override
  @Memoized
  public String getQualifiedJsName() {
    return HasJsNameInfo.buildQualifiedJsName(getJsNamespace(), getSimpleJsName());
  }

  /**
   * Returns the JsInfo of the method if it is a record component accessor. Otherwise returns null.
   */
  @Nullable
  private JsInfo getInheritedRecordAccessorJsInfo() {
    if (!isRecordComponentAccessor()) {
      return null;
    }

    FieldDescriptor fieldDescriptor = getEnclosingTypeDescriptor().getFieldDescriptor(getName());
    if (fieldDescriptor == null) {
      // This should never happen except kotlin header jar that hides private fields (b/508481530).
      return null;
    }
    JsInfo fieldJsInfo = fieldDescriptor.getOriginalJsInfo();
    if (fieldJsInfo.getJsMemberType() != JsMemberType.PROPERTY) {
      return null;
    }

    return fieldJsInfo.toBuilder()
        .setJsMemberType(JsMemberType.GETTER)
        // For inheritance purposes, we should consider always always as having a JsMember
        // annotation even if the component was not originally annotated since we don't want to
        // inherit from the parent JsMember type.
        .setHasJsMemberAnnotation(true)
        .build();
  }

  /** Returns true if the method inherits the JsInfo from {@code methodDescriptor}. */
  public boolean canInheritsJsInfoFrom(MethodDescriptor methodDescriptor) {
    return getJsMemberCompatibilitySignature()
        .equals(methodDescriptor.getJsMemberCompatibilitySignature());
  }

  /**
   * Returns a signature used to decided whether two JsMethods can or not share the same property
   * name.
   *
   * <p>The Java signature, returned by getSignature(), that is used to compute overrides only
   * considers parameters but not return types. Since specializing the return types does not affect
   * the contract. In Kotlin, on the other hand, you can specialize the return to a primitive type
   * which can not be used if the contract assumed a reference type as a return. So two methods that
   * only differ in the return type, with one returning a primitive and the other a reference type,
   * cannot both use the same name.
   */
  @Memoized
  String getJsMemberCompatibilitySignature() {
    if (isAccidentalOverride()) {
      return getBridgeTarget().getJsMemberCompatibilitySignature();
    }
    if (getAbiDescriptor() != this) {
      return getAbiDescriptor().getJsMemberCompatibilitySignature();
    }
    String returnType =
        getReturnTypeDescriptor().isPrimitive()
                || AstUtils.isNonNativeJsEnum(getReturnTypeDescriptor())
            ? getSignatureStringForParameter(getReturnTypeDescriptor())
            : "Reference";
    return getSignature() + ":" + returnType;
  }

  public boolean isPropertyGetter() {
    return isJsPropertyGetter() || getOrigin() == MethodOrigin.SYNTHETIC_PROPERTY_GETTER;
  }

  public boolean isPropertySetter() {
    return isJsPropertySetter() || getOrigin() == MethodOrigin.SYNTHETIC_PROPERTY_SETTER;
  }

  public boolean isPropertyAccessor() {
    return isPropertyGetter() || isPropertySetter();
  }

  /**
   * Returns true if the method is a getter for a J2ObjC property.
   *
   * <p>This is a getter if it is a declaration, has no parameters, has a non-void return type, and
   * either it has a {@code com.google.j2objc.annotations.Property} annotation or it overrides a
   * method that has a {@code com.google.j2objc.annotations.Property} annotation.
   *
   * <p>Note that the annotation is ignored in overrides.
   */
  public boolean isJ2ObjCPropertyGetter() {
    if (!isDeclaration()) {
      return getDeclarationDescriptor().isJ2ObjCPropertyGetter();
    }

    if (isConstructor()) {
      return false;
    }

    if (!getParameterDescriptors().isEmpty()) {
      return false;
    }

    if (TypeDescriptors.isPrimitiveVoid(getReturnTypeDescriptor())) {
      return false;
    }

    return getJavaOverriddenMethodDescriptors().isEmpty()
        ? hasJ2ObjCPropertyAnnotation()
        : getJavaOverriddenMethodDescriptors().stream()
            .filter(m -> m.getJavaOverriddenMethodDescriptors().isEmpty())
            .anyMatch(m -> m.hasJ2ObjCPropertyAnnotation());
  }

  /**
   * Returns true if the method has a {@code com.google.j2objc.annotations.Property} annotation
   * either on the method itself or on the enclosing type, unless the method is annotated with
   * {@code com.google.j2objc.annotations.Property.Suppress}.
   */
  private boolean hasJ2ObjCPropertyAnnotation() {
    if (hasAnnotation("com.google.j2objc.annotations.Property.Suppress")) {
      return false;
    }

    if (hasAnnotation("com.google.j2objc.annotations.Property")) {
      return true;
    }

    if (getEnclosingTypeDescriptor()
        .getTypeDeclaration()
        .hasAnnotation("com.google.j2objc.annotations.Property")) {
      return true;
    }

    return false;
  }

  @Override
  public boolean isCustomIsInstanceMethod() {
    return getOrigin() == MethodOrigin.SOURCE
        && getParameterDescriptors().size() == 1
        && getName().equals(IS_INSTANCE_METHOD_NAME);
  }

  /** Returns true if this descriptor and {@code other} refer to the same method declaration. */
  // TODO(b/372055363): This should be equivalent to
  //  `getDeclarationDescriptor().equals(other.getDeclarationDescriptor())`
  public boolean isSameMethod(MethodDescriptor other) {
    return getEnclosingTypeDescriptor().isSameBaseType(other.getEnclosingTypeDescriptor())
        && getDeclarationDescriptor()
            .getSignature()
            .equals(other.getDeclarationDescriptor().getSignature());
  }

  @Override
  @Memoized
  public boolean isOrOverridesJavaLangObjectMethod() {
    if (!isPolymorphic()) {
      return false;
    }

    if (isJavaLangObject(getEnclosingTypeDescriptor())) {
      return true;
    }

    return TypeDescriptors.get().javaLangObject.getDeclaredMethodDescriptors().stream()
        .anyMatch(this::isOverride);
  }

  /** Returns {@code true} if this method overrides a JsMethod. */
  @Memoized
  public boolean isOrOverridesJsMethod() {
    return isJsMethod()
        || getJavaOverriddenMethodDescriptors().stream().anyMatch(MethodDescriptor::isJsMethod);
  }

  @Override
  @Memoized
  public String getBinaryName() {
    return getOrigin().getName() == null ? getName() : getOrigin().getName();
  }

  @Override
  public String getMangledName() {
    if (!useClosureManglingPatterns()) {
      // Do not use JsInfo when producing mangled names for wasm.
      return getStandardMangledName();
    }

    return getClosureMangledName();
  }

  /**
   * Returns the name for this methoanceld descriptor using Closure-style mangling patterns which
   * takes into account JS members.
   */
  @Memoized
  public String getClosureMangledName() {
    // Methods that share the ABI of another method (e.g. generalizing bridges) are the same slot
    // and share its name.
    if (getAbiDescriptor() != this) {
      return getAbiDescriptor().getClosureMangledName();
    }

    if (isJsConstructor() || getOrigin() == MethodOrigin.SYNTHETIC_NOOP_JAVASCRIPT_CONSTRUCTOR) {
      return "constructor";
    }

    if (isPropertyGetter()) {
      return "get$$" + computePropertyMangledName(/* useClosureManglingPatterns= */ true);
    }

    if (isPropertySetter()) {
      return "set$$" + computePropertyMangledName(/* useClosureManglingPatterns= */ true);
    }

    if (isJsMethod()) {
      return getSimpleJsName();
    }

    if (getOrigin().isSyntheticInstanceOfSupportMember() || isCustomIsInstanceMethod()) {
      // Class support methods, like $isInstance and $markImplementor, should not be mangled.
      return getName();
    }

    // All special cases have been handled. Go ahead and construct the mangled name for a plain
    // Java method.
    return getStandardMangledName();
  }

  @Memoized
  String getStandardMangledName() {
    // Methods that share the ABI of another method (e.g. generalizing bridges) are the same slot
    // and share its name.
    if (getAbiDescriptor() != this) {
      return getAbiDescriptor().getStandardMangledName();
    }

    if (getOrigin().isWasmBoundaryMethod()) {
      // The ABI of boundary methods does not determine a distinct name (see
      // MethodOrigin#isWasmBoundaryMethod), so their name is derived from the method they were
      // created for, made distinct by their own prefix.
      return getManglingPrefix() + getBridgeTarget().getStandardMangledName();
    }

    String suffix = "";
    if (isInstanceMember()) {
      // Only use suffixes for instance methods. Static methods are always called through the
      // right constructor, no need to add a suffix to avoid collisions.
      suffix =
          switch (getVisibility()) {
            case PRIVATE ->
                // To ensure that private methods never override each other.
                "_$p_" + getEnclosingTypeDescriptor().getMangledName();
            case PACKAGE_PRIVATE ->
                // To ensure that package private methods only override one another when
                // they are in the same package.
                "_$pp_"
                    + getEnclosingTypeDescriptor()
                        .getTypeDeclaration()
                        .getPackageName()
                        .replace('.', '_');
            default -> "";
          };
    }

    if (isSuspendFunction()) {
      // Suspend functions are considered to have separate namespace so a suffix is added to
      // differentiate them from regular functions. Since they get an implicit Continuation
      // parameter which becomes part of our signature, the suffix avoids conflicts with a regular
      // functions that explicitly declare a Continuation typed parameter.
      suffix += "_$s_";
    }

    return buildMangledName(getAbiSignature() + suffix);
  }

  /**
   * Returns a string that identifies the parameter and return types of the ABI of the method (see
   * {@link #getAbiDescriptor}).
   *
   * <p>Constructors and constructor factories omit the return type.
   */
  @Memoized
  public String getAbiSignature() {
    if (getAbiDescriptor() != this) {
      return getAbiDescriptor().getAbiSignature();
    }

    Stream<TypeDescriptor> signatureDescriptors = getParameterTypeDescriptors().stream();
    if (!isConstructor() && getOrigin() != MethodOrigin.SYNTHETIC_FACTORY_FOR_CONSTRUCTOR) {
      // Constructors and constructor related factories always return the enclosing class type and
      // there is no need to make the mangled name longer unnecessarily.
      // TODO(b/241302441): Consider mangling all the methods the same way without exceptions.
      signatureDescriptors =
          Stream.concat(signatureDescriptors, Stream.of(getReturnTypeDescriptor()));
    }

    return signatureDescriptors
        .map(TypeDescriptor::toRawTypeDescriptor)
        .map(TypeDescriptor::getMangledName)
        .collect(joining("__"));
  }

  /**
   * Returns the descriptor whose parameter and return types define the signature of the compiled
   * method, i.e. the types of the values that actually flow in and out of it at runtime.
   *
   * <p>For generalizing bridges and abstract stubs those are the types of the method they override,
   * which might be more general than the declared ones. The bridge method is responsible for
   * casting the parameters to the appropriate type before forwarding to the actual implementation.
   */
  @Memoized
  public MethodDescriptor getAbiDescriptor() {
    if (!isDeclaration()) {
      return getDeclarationDescriptor().getAbiDescriptor();
    }
    if (isGeneralizingBridge() || isAbstractStub()) {
      // Generalizing bridges are methods that fill the gap between the overridden parent method and
      // a specialized override. Abstract stubs override a parent method with a given signature. In
      // both cases, the parameter/return types for these methods do not determine the signature,
      // since it needs to match the method that they are actually overriding.
      return getBridgeOrigin().getAbiDescriptor();
    }
    return this;
  }

  @Override
  String getManglingPrefix() {
    String name = getName();
    checkState(!getOrigin().getPrefix().isEmpty() || name.startsWith("$"));

    // Do not add a prefix to user written methods whose name start with '$'. Some of those internal
    // members like $create, $isInstance, etc could also be provided by the user to customize the
    // behaviour.
    boolean isInternal = name.startsWith("$") && !getOrigin().isSynthetic();
    return isInternal ? "" : getOrigin().getPrefix();
  }

  /**
   * Returns whether this method descriptor overrides the provided method descriptor from the
   * Java/Kotlin source perspective.
   *
   * <p>This includes both real and accidental overrides.
   */
  public boolean isOverride(MethodDescriptor that) {
    // In Java source a package-private method cannot override a public or protected method, so
    // this guard specifically handles synthetic package-private visibility bridges
    // (MethodOrigin.GENERALIZING_BRIDGE synthesized by AddVisibilityMethodBridgesJ2kt) in
    // subclasses where a supertype already exposed that signature.
    if (getVisibility().isPackagePrivate() && !that.getVisibility().isPackagePrivate()) {
      return false;
    }

    // To override a package private method one must reside in the same package.
    if (that.getVisibility().isPackagePrivate()
        && !getEnclosingTypeDescriptor().isInSamePackage(that.getEnclosingTypeDescriptor())) {
      return false;
    }

    return isOverrideIgnoringPackage(that);
  }

  /**
   * Returns whether this method descriptor overrides the provided method descriptor from the
   * Java/Kotlin source perspective, ignoring package restrictions on package-private methods.
   *
   * <p>This includes both real and accidental overrides.
   */
  private boolean isOverrideIgnoringPackage(MethodDescriptor that) {
    // A method can not override itself.
    if (this == that) {
      return false;
    }
    // Static methods do not participate in override chains.
    if (this.isStatic() || that.isStatic()) {
      return false;
    }
    Visibility thisVisibility = this.getVisibility();
    Visibility thatVisibility = that.getVisibility();
    // Private methods can not override nor can they be overridden.
    if (thisVisibility.isPrivate() || thatVisibility.isPrivate()) {
      return false;
    }
    // Methods can only have the same signature if they have the same number of parameters and
    // name. Since this is called for all the methods of all the supertypes (e.g. to compute the
    // overridden methods), check that first to avoid building the signatures, which is relatively
    // expensive.
    if (getParameterDescriptors().size() != that.getParameterDescriptors().size()
        || !getNameApplyingKotlinRenames().equals(that.getNameApplyingKotlinRenames())) {
      return false;
    }

    SourceLanguage overrideSemanticsLanguages = getOverrideSemanticsLanguage(this, that);
    return getSignature(overrideSemanticsLanguages)
        .equals(that.getSignature(overrideSemanticsLanguages));
  }

  /**
   * Returns the semantics used to determine overrides; if any method is written in Kotlin, kotlin
   * semantics are used.
   */
  private static SourceLanguage getOverrideSemanticsLanguage(
      MethodDescriptor overridenMethod, MethodDescriptor overridingMethod) {
    var overridenMethodLang =
        overridenMethod.getEnclosingTypeDescriptor().getTypeDeclaration().getSourceLanguage();
    var overridingMethodLang =
        overridingMethod.getEnclosingTypeDescriptor().getTypeDeclaration().getSourceLanguage();
    return overridenMethodLang == SourceLanguage.KOTLIN
            || overridingMethodLang == SourceLanguage.KOTLIN
        ? SourceLanguage.KOTLIN
        : SourceLanguage.JAVA;
  }

  /** Returns {@code true} is {@code this} has the same signature as {@code that}. */
  public boolean isSameSignature(MethodDescriptor that) {
    return getSignature().equals(that.getSignature());
  }

  public Visibility getJsVisibility() {
    // TODO(b/29632512): stop overriding visibility and reflect the java visibilities.
    return getOrigin().overriddenJsVisibility;
  }

  /** Returns a signature suitable for override checking from the Java source perspective. */
  @Memoized
  public String getSignature() {
    return getSignature(getEnclosingTypeDescriptor().getTypeDeclaration().getSourceLanguage());
  }

  public String getSignature(SourceLanguage sourceLanguage) {
    boolean isKotlinType = sourceLanguage == SourceLanguage.KOTLIN;
    ImmutableList<TypeDescriptor> parameterTypeDescriptors =
        isKotlinType
            // In Kotlin types, non-nullable Int has the signature of primitive int (same
            // for all non-nullable "primitive" types).
            ? convertNonNullableBoxedTypesToPrimitives(getParameterTypeDescriptors())
            : getParameterTypeDescriptors();
    return buildMethodSignature(
        getNameApplyingKotlinRenames(), parameterTypeDescriptors, isSuspendFunction());
  }

  /** Returns the method name but accounts for kotlin's rename of certain methods. */
  private String getNameApplyingKotlinRenames() {
    return getKotlinOverrideName() != null ? getKotlinOverrideName() : getName();
  }

  private ImmutableList<TypeDescriptor> convertNonNullableBoxedTypesToPrimitives(
      ImmutableList<TypeDescriptor> parameterTypeDescriptors) {
    return parameterTypeDescriptors.stream()
        .map(typeDescriptor ->
            TypeDescriptors.isBoxedType(typeDescriptor.toRawTypeDescriptor())
                    && !typeDescriptor.isNullable()
                ? typeDescriptor.toRawTypeDescriptor().toUnboxedType()
                : typeDescriptor)
        .collect(toImmutableList());
  }

  /**
   * The override key defines a grouping of method descriptors at a type that will be handled by the
   * same actual implementation.
   *
   * <p>The difference between an override signature and an override key is that the override key
   * will be different for package private methods in different packages even if they have the same
   * signature.
   */
  String getOverrideKey(SourceLanguage sourceLanguage) {
    checkState(isPolymorphic());
    return getVisibility().isPackagePrivate()
        ? getPackagePrivateOverrideKey(sourceLanguage)
        : getSignature(sourceLanguage);
  }

  // This is a somewhat hacky way to differentiate package private override keys. A more principled
  // approach is to introduce a value type with two fields, so that we can use it as a key in
  // the maps used for the bridge method computations.
  private static final String PACKAGE_PRIVATE_MARKER = "{pp}-";

  String getPackagePrivateOverrideKey(SourceLanguage sourceLanguage) {
    return getSignature(sourceLanguage)
        + PACKAGE_PRIVATE_MARKER
        + getEnclosingTypeDescriptor().getTypeDeclaration().getPackageName();
  }

  public MethodDescriptor transform(Consumer<? super Builder> transformer) {
    Builder builder = toBuilder();
    if (!isDeclaration()) {
      builder.setDeclarationDescriptor(getDeclarationDescriptor().transform(transformer));
    }
    transformer.accept(builder);
    return builder.build();
  }

  public abstract Builder toBuilder();

  public static Builder builder() {
    return new AutoValue_MethodDescriptor.Builder()
        // Default values.
        .setVisibility(Visibility.PUBLIC)
        .setAnnotations(ImmutableList.of())
        .setAbstract(false)
        .setSynchronized(false)
        .setConstructor(false)
        .setDefaultMethod(false)
        .setRecordComponentAccessor(false)
        .setNative(false)
        .setStatic(false)
        .setFinal(false)
        .setSuspendFunction(false)
        .setOrigin(MethodOrigin.SOURCE)
        .setParameterDescriptors(ImmutableList.of())
        .setReturnTypeDescriptor(PrimitiveTypes.VOID)
        .setThrownTypeDescriptors(ImmutableList.of())
        .setTypeParameterTypeDescriptors(ImmutableList.of())
        .setTypeArgumentTypeDescriptors(ImmutableList.of());
  }

  /** Returns a description that is useful for error messages. */
  @Override
  public String getReadableDescription() {
    String parameterString =
        getParameterDescriptors().stream()
            .map(MethodDescriptor::getParameterReadableDescription)
            .collect(joining(", "));

    TypeDeclaration enclosingTypeDeclaration = getEnclosingTypeDescriptor().getTypeDeclaration();
    if (isConstructor()) {
      return String.format(
          "%s(%s)", enclosingTypeDeclaration.getReadableDescription(), parameterString);
    }
    return String.format(
        "%s %s.%s(%s)",
        getReturnTypeDescriptor().getReadableDescription(),
        enclosingTypeDeclaration.getReadableDescription(),
        getName(),
        parameterString);
  }

  private static String getParameterReadableDescription(ParameterDescriptor parameterDescriptor) {
    TypeDescriptor parameterTypeDescriptor =
        parameterDescriptor.getTypeDescriptor().toRawTypeDescriptor();
    if (parameterDescriptor.isVarargs()) {
      ArrayTypeDescriptor parameterArrayTypeDescriptor =
          (ArrayTypeDescriptor) parameterTypeDescriptor;
      return String.format(
          "%s...",
          parameterArrayTypeDescriptor.getComponentTypeDescriptor().getReadableDescription());
    } else if (parameterDescriptor.isJsOptional()) {
      return String.format("@JsOptional %s", parameterTypeDescriptor.getReadableDescription());
    }
    return parameterTypeDescriptor.getReadableDescription();
  }

  /**
   * Returns a set of the method descriptors that are overridden by {@code methodDescriptor}
   * according to {@code isOverrideFunction}.
   */
  public ImmutableSet<MethodDescriptor> getOverriddenMethodDescriptors(
      Predicate<MethodDescriptor> isOverrideFunction) {
    if (!isPolymorphic()) {
      return ImmutableSet.of();
    }

    return getEnclosingTypeDescriptor().getAllSuperTypesIncludingSelf().stream()
        .filter(t -> t != getEnclosingTypeDescriptor())
        .flatMap(t -> t.getDeclaredMethodDescriptors().stream())
        .filter(MethodDescriptor::isPolymorphic)
        .filter(isOverrideFunction)
        .collect(toImmutableSet());
  }

  /**
   * Returns a set of the method descriptors that are overridden by {@code methodDescriptor} from
   * the Java semantics perspective.
   */
  @Memoized
  public ImmutableSet<MethodDescriptor> getJavaOverriddenMethodDescriptors() {
    return getOverriddenMethodDescriptors(this::isOverride);
  }

  /**
   * Returns whether this method descriptor overrides other method descriptor from the Java semantic
   * perspective.
   */
  public boolean isJavaOverride() {
    return !getJavaOverriddenMethodDescriptors().isEmpty();
  }

  /**
   * Returns a set of the method descriptors that are overridden by {@code methodDescriptor} from
   * the J2KT perspective.
   */
  @Memoized
  public ImmutableSet<MethodDescriptor> getJ2ktOverriddenMethodDescriptors() {
    return getOverriddenMethodDescriptors(this::isOverrideIgnoringPackage);
  }

  /**
   * Returns a set of the method descriptors that are overridden by {@code methodDescriptor} from
   * the JavaScript perspective.
   */
  @Memoized
  public ImmutableSet<MethodDescriptor> getJsOverriddenMethodDescriptors() {
    if (!isPolymorphic()) {
      return ImmutableSet.of();
    }

    var overriddenMethodsBuilder = ImmutableSet.<MethodDescriptor>builder();

    getEnclosingTypeDescriptor()
        .getSuperTypesStream()
        // Remove java.lang.Object as a supertype if the type is an interface since in JavaScript
        // interface methods never override class methods.
        .filter(t -> !(getEnclosingTypeDescriptor().isInterface() && isJavaLangObject(t)))
        .flatMap(t -> t.getPolymorphicMethods().stream())
        .filter(m -> m.getClosureMangledName().equals(getClosureMangledName()))
        .forEach(m -> overriddenMethodsBuilder.add(m).addAll(m.getJsOverriddenMethodDescriptors()));

    return overriddenMethodsBuilder.build();
  }

  public boolean isJsOverride() {
    return getJsOverriddenMethodDescriptors().stream().anyMatch(MethodDescriptor::isJsOverrideable);
  }

  /**
   * Whether it is valid to emit a JsDoc @override annotations for methods that override methods in
   * this type.
   */
  boolean isJsOverrideable() {
    return !isJsOverlay()
        && !getEnclosingTypeDescriptor().isStarOrUnknown()
        && !getEnclosingTypeDescriptor().isJsFunctionInterface();
  }

  @Override
  public boolean isKtProperty() {
    return getJ2ktInfo().isProperty()
        || getEnclosingTypeDescriptor().isAnnotation()
        || isJ2ObjCPropertyGetter()
        || isRecordComponentAccessor();
  }

  @Override
  public MethodDescriptor specializeTypeVariables(
      Map<TypeVariable, TypeDescriptor> applySpecializedTypeArgumentByTypeParameters) {
    return specializeTypeVariables(
        TypeDescriptors.mappingFunctionFromMap(applySpecializedTypeArgumentByTypeParameters));
  }

  @Override
  public MethodDescriptor specializeTypeVariables(
      Function<TypeVariable, ? extends TypeDescriptor> replacingTypeDescriptorByTypeVariable) {
    if (AstUtils.isIdentityFunction(replacingTypeDescriptorByTypeVariable)) {
      return this;
    }
    // First specialize the type parameters/type arguments since that might introduce new captures
    // that need to be propagated. e.g.
    // class A<T> {
    //   <S extends List<T>, U extends S> void m(X<U>) {...}
    // }
    //
    // class B extends A<String> {
    //    // <S1 extends List<String>, U1 extends S1> void m(X<U1>)  should be the bridge here.
    // }
    //

    // Specializing a declaration means specializing the type parameters; whereas specializing a
    // usage site, means specializing the type variables that might appear in the current
    // type arguments.
    ImmutableList<? extends TypeDescriptor> typeArgumentTypeDescriptors =
        isDeclaration() ? getTypeParameterTypeDescriptors() : getTypeArgumentTypeDescriptors();

    // Compute the new specialization mapping by creating replacement type variables whenever
    // bounds need to be specialized.
    var updatedReplacingTypeDescriptorByTypeVariable =
        propagateChangesInBounds(
            typeArgumentTypeDescriptors, replacingTypeDescriptorByTypeVariable);

    // Specialize the type arguments using the updated mapping.
    ImmutableList<TypeDescriptor> specializedTypeArgumentDescriptors =
        typeArgumentTypeDescriptors.stream()
            .map(typeDescriptor ->
                typeDescriptor.specializeTypeVariables(
                    updatedReplacingTypeDescriptorByTypeVariable))
            .collect(toImmutableList());

    // Specialize the return type using the updated mapping.
    TypeDescriptor returnTypeDescriptor = getReturnTypeDescriptor();
    TypeDescriptor specializedReturnTypeDescriptor =
        returnTypeDescriptor.specializeTypeVariables(updatedReplacingTypeDescriptorByTypeVariable);

    // Specialize the parameters type using the updated mapping.
    ImmutableList<TypeDescriptor> parameterTypeDescriptors = getParameterTypeDescriptors();
    ImmutableList<TypeDescriptor> specializedParameterTypeDescriptors =
        parameterTypeDescriptors.stream()
            .map(typeDescriptor ->
                typeDescriptor.specializeTypeVariables(
                    updatedReplacingTypeDescriptorByTypeVariable))
            .collect(toImmutableList());

    DeclaredTypeDescriptor enclosingTypeDescriptor = getEnclosingTypeDescriptor();
    DeclaredTypeDescriptor specializedEnclosingTypeDescriptor =
        isStatic()
            ? enclosingTypeDescriptor
            : enclosingTypeDescriptor.specializeTypeVariables(
                updatedReplacingTypeDescriptorByTypeVariable);

    if (specializedEnclosingTypeDescriptor.equals(getEnclosingTypeDescriptor())
        && specializedTypeArgumentDescriptors.equals(typeArgumentTypeDescriptors)
        && specializedReturnTypeDescriptor.equals(returnTypeDescriptor)
        && specializedParameterTypeDescriptors.equals(parameterTypeDescriptors)) {
      // Nothing has changed, return the original descriptor.
      return this;
    }

    return toBuilder()
        .setDeclarationDescriptor(getDeclarationDescriptor())
        .setTypeArgumentTypeDescriptors(specializedTypeArgumentDescriptors)
        .setReturnTypeDescriptor(specializedReturnTypeDescriptor)
        .updateParameterTypeDescriptors(specializedParameterTypeDescriptors)
        .setEnclosingTypeDescriptor(specializedEnclosingTypeDescriptor)
        .build();
  }

  private Function<TypeVariable, ? extends TypeDescriptor> propagateChangesInBounds(
      ImmutableList<? extends TypeDescriptor> argumentTypeDescriptors,
      Function<TypeVariable, ? extends TypeDescriptor> replacingTypeDescriptorByTypeVariable) {
    if (argumentTypeDescriptors.isEmpty()) {
      return replacingTypeDescriptorByTypeVariable;
    }

    TypeDescriptor nextArgument = Iterables.getFirst(argumentTypeDescriptors, null);
    return propagateChangesInBounds(
        argumentTypeDescriptors.subList(1, argumentTypeDescriptors.size()),
        maybeIntroduceNewTypeVariable(nextArgument, replacingTypeDescriptorByTypeVariable));
  }

  private static Function<TypeVariable, ? extends TypeDescriptor> maybeIntroduceNewTypeVariable(
      TypeDescriptor typeDescriptor,
      Function<TypeVariable, ? extends TypeDescriptor> replacingTypeDescriptorByTypeVariable) {
    if (!typeDescriptor.isTypeVariable()) {
      // Not a type variable, nothing to do.
      return replacingTypeDescriptorByTypeVariable;
    }

    var typeVariable = ((TypeVariable) typeDescriptor).toDeclaration();
    if (typeVariable.isWildcardOrCapture()) {
      // Wildcards bounds are specialized directly by `specializeTypeVariables` since the
      // declaration is implicit in the usage.
      // TODO(b/246332093): Captures in the current state are in most places handled like wildcards
      // until we improve the modeling; the scenarios where we rely heavily in substitution (e.g.
      // bridge construction) do not involve captures.
      return replacingTypeDescriptorByTypeVariable;
    }

    if (!typeVariable
        .specializeTypeVariables(replacingTypeDescriptorByTypeVariable)
        .equals(typeVariable)) {
      // If the type variable will be replaced, there is no need to change their bounds, e.g.
      //
      //   <S, T extends X<S>>
      //
      // with a mapping
      //
      //     S -> A
      //     T -> B
      //
      // will result in
      //
      //    <A, B>
      //
      return replacingTypeDescriptorByTypeVariable;
    }

    // Check if the bound is affected.
    var boundTypeDescriptor = typeVariable.getUpperBoundTypeDescriptor();
    var specializedBoundTypeDescriptor =
        boundTypeDescriptor.specializeTypeVariables(replacingTypeDescriptorByTypeVariable);
    if (boundTypeDescriptor.equals(specializedBoundTypeDescriptor)) {
      return replacingTypeDescriptorByTypeVariable;
    }

    // The bound was specialized, introduce a new type variable and add it to the replacement
    // function.
    TypeVariable replacementTypeVariable =
        TypeVariable.builder()
            .setName(typeVariable.getName())
            .setUniqueKey(
                typeVariable.getUniqueKey()
                    + "#SpecializedBound#"
                    + specializedBoundTypeDescriptor.getUniqueId())
            .setUpperBoundTypeDescriptorFactory(self ->
                // The bound might also refer to the variable that is being replaced, e.g. in
                //
                //   T extends X<T, U>
                //
                // if there is a replacement U -> V, the declaration needs to be
                //
                //  T1 extends X<T1, V>.
                specializedBoundTypeDescriptor.specializeTypeVariables(
                    ImmutableMap.of(typeVariable, self)))
            .build();

    return tv ->
        tv.equals(typeVariable)
            ? replacementTypeVariable
            : replacingTypeDescriptorByTypeVariable.apply(tv);
  }

  /**
   * Returns the mapping between all the type variables in the type arguments.
   *
   * <p>Note: It does not include the mapping for wildcards; hence this parameterization is not
   * enough to recreate a method descriptor from its declaration.
   */
  @Memoized
  public Map<TypeVariable, TypeDescriptor> getLocalParameterization() {
    Map<TypeVariable, TypeDescriptor> parameterization = new LinkedHashMap<>();
    Streams.forEachPair(
        getDeclarationDescriptor().getTypeParameterTypeDescriptors().stream(),
        getTypeArgumentTypeDescriptors().stream(),
        parameterization::put);
    return parameterization;
  }

  /**
   * Returns the mapping between all the type variables in the enclosing context and the type
   * arguments.
   *
   * <p>Note: It does not include the mapping for wildcards; hence this parameterization is not
   * enough to recreate a method descriptor from its declaration.
   */
  @Memoized
  public Map<TypeVariable, TypeDescriptor> getParameterization() {
    Map<TypeVariable, TypeDescriptor> parameterization =
        new LinkedHashMap<>(getLocalParameterization());
    if (!isStatic()) {
      parameterization.putAll(getEnclosingTypeDescriptor().getParameterization());
    }
    return parameterization;
  }

  @Override
  public final String toString() {
    StringBuilder sb = new StringBuilder();
    switch (getJsInfo().getJsMemberType()) {
      case METHOD -> sb.append("@JsMethod ");
      case PROPERTY -> sb.append("@JsProperty ");
      case CONSTRUCTOR -> sb.append("@JsConstructor ");
      default -> {}
    }
    if (isSuspendFunction()) {
      sb.append("suspend ");
    }
    if (isStatic()) {
      sb.append("static ");
    }
    if (isDefaultMethod()) {
      sb.append("default ");
    }

    sb.append(getReturnTypeDescriptor().getReadableDescription())
        .append(" ")
        .append(getEnclosingTypeDescriptor().getSimpleSourceName())
        .append('.')
        .append(getName())
        .append(
            getParameterTypeDescriptors().stream()
                .map(TypeDescriptor::getReadableDescription)
                .collect(joining(",", "(", ")")));
    if (getVisibility().isPackagePrivate()) {
      sb.append(" pp");
    }
    if (!getOrigin().equals(MethodOrigin.SOURCE)) {
      sb.append(" [" + getOrigin().name() + "]");
    }
    return sb.toString();
  }

  @Override
  MemberDescriptor acceptInternal(Processor processor) {
    return Visitor_MethodDescriptor.visit(processor, this);
  }

  /** A Builder for MethodDescriptors. */
  @AutoValue.Builder
  public abstract static class Builder implements HasAnnotations {

    public abstract Builder setDefaultMethod(boolean isDefault);

    public abstract Builder setNative(boolean isNative);

    public abstract Builder setStatic(boolean isStatic);

    public abstract Builder setConstructor(boolean isConstructor);

    public abstract Builder setRecordComponentAccessor(boolean isRecordComponentAccessor);

    public abstract Builder setAbstract(boolean isAbstract);

    public abstract Builder setSynchronized(boolean isSynchronized);

    public abstract Builder setFinal(boolean isFinal);

    public abstract Builder setSuspendFunction(boolean suspendFunction);

    public abstract Builder setKotlinOverrideName(@Nullable String kotlinOverrideName);

    public Builder makeAbstractStub(MethodDescriptor methodDescriptor) {
      return setBridgeOrigin(methodDescriptor)
          .setOrigin(MethodOrigin.ABSTRACT_STUB)
          .setBridgeTarget(null)
          .makeDeclaration()
          // Clear properties that might have been carried over when creating this
          // descriptor from an existing one.
          .setDefaultMethod(false)
          .setAbstract(true)
          .setNative(false);
    }

    public Builder makeBridge(
        MethodOrigin methodOrigin,
        MethodDescriptor originDescriptor,
        MethodDescriptor targetDescriptor) {
      return setBridgeOrigin(originDescriptor)
          .setOrigin(methodOrigin)
          .setBridgeTarget(targetDescriptor)
          .makeDeclaration()
          // Clear properties that might have been carried over when creating this
          // descriptor from an existing one.
          .setDefaultMethod(false)
          .setAbstract(false)
          .setNative(false);
    }

    public Builder makeAccidentalOverride(MethodDescriptor targetDescriptor) {
      return setBridgeOrigin(null)
          .setOrigin(MethodOrigin.ACCIDENTAL_OVERRIDE)
          .setBridgeTarget(targetDescriptor)
          .makeDeclaration()
          // Clear properties that might have been carried over when creating this
          // descriptor from an existing one.
          .setDefaultMethod(false)
          .setAbstract(false)
          .setNative(false);
    }

    /** Makes a Wasm JsInterop boundary method (see MethodOrigin#isWasmBoundaryMethod). */
    public Builder makeWasmBoundaryMethod(
        MethodOrigin methodOrigin, MethodDescriptor targetDescriptor) {
      checkArgument(methodOrigin.isWasmBoundaryMethod());
      return setBridgeOrigin(null)
          .setOrigin(methodOrigin)
          .setBridgeTarget(targetDescriptor)
          .makeDeclaration()
          .setVisibility(Visibility.PRIVATE)
          // Boundary methods are not JsMembers themselves; they are called from JavaScript on
          // behalf
          // of their bridge target.
          .setOriginalJsInfo(JsInfo.NONE)
          // Clear properties that might have been carried over when creating this
          // descriptor from an existing one.
          .setDefaultMethod(false)
          .setAbstract(false)
          .setNative(false);
    }

    public Builder makeNativeImport(MethodDescriptor nativeMethodDescriptor) {
      return setBridgeTarget(nativeMethodDescriptor)
          .setOrigin(MethodOrigin.WASM_JS_NATIVE_IMPORT_REDECLARATION);
    }

    public Builder makeDeclaration() {
      // Replace type variables as some might haven been replaced due to changes in bounds.
      var typeParameters = new ArrayList<>(getTypeParameterTypeDescriptors());

      int i = 0;
      // Argument list might be shorter than parameter list due to raw types.
      for (var argument : getTypeArgumentTypeDescriptors()) {
        if (isFreeTypeVariable(argument)) {
          typeParameters.set(i, (TypeVariable) argument);
        }
        i++;
      }

      return setDeclarationDescriptor(null)
          .setTypeParameterTypeDescriptors(typeParameters)
          .setTypeArgumentTypeDescriptors(ImmutableList.of());
    }

    private static boolean isFreeTypeVariable(TypeDescriptor typeDescriptor) {
      return typeDescriptor.isTypeVariable() && !typeDescriptor.isWildcardOrCapture();
    }

    /** Internal use only. Use {@link #makeBridge}. */
    abstract Builder setBridgeOrigin(MethodDescriptor bridgeOrigin);

    /** Internal use only. Use {@link #makeBridge}. */
    abstract Builder setBridgeTarget(MethodDescriptor bridgeOrigin);

    public abstract Builder setEnclosingTypeDescriptor(
        DeclaredTypeDescriptor enclosingTypeDescriptor);

    public abstract Builder setEnclosingMethodDescriptor(
        @Nullable MethodDescriptor enclosingMethodDescriptor);

    public abstract DeclaredTypeDescriptor getEnclosingTypeDescriptor();

    public abstract Builder setName(String name);

    public abstract Builder setReturnTypeDescriptor(TypeDescriptor returnTypeDescriptor);

    public abstract TypeDescriptor getReturnTypeDescriptor();

    public abstract Builder setVisibility(Visibility visibility);

    @Override
    public abstract ImmutableList<Annotation> getAnnotations();

    abstract Builder setOriginalJsInfoInternal(JsInfo jsInfo);

    @CanIgnoreReturnValue
    public Builder setOriginalJsInfo(JsInfo jsInfo) {
      return setOriginalJsInfoInternal(jsInfo);
    }

    @Nullable
    abstract JsInfo getOriginalJsInfoInternal();

    abstract Builder setOriginalJ2ktInfoInternal(J2ktInfo j2ktInfo);

    @CanIgnoreReturnValue
    public Builder setOriginalJ2ktInfo(J2ktInfo j2ktInfo) {
      return setOriginalJ2ktInfoInternal(j2ktInfo);
    }

    public abstract Builder setAnnotations(List<Annotation> annotations);

    public abstract Builder setOrigin(MethodOrigin methodOrigin);

    public abstract Builder setTypeParameterTypeDescriptors(
        Iterable<TypeVariable> typeParameterTypeDescriptors);

    @CanIgnoreReturnValue
    public Builder addTypeParameterTypeDescriptors(
        int index, TypeVariable... typeParameterTypeDescriptors) {
      return addTypeParameterTypeDescriptors(index, Arrays.asList(typeParameterTypeDescriptors));
    }

    @CanIgnoreReturnValue
    public Builder addTypeParameterTypeDescriptors(
        int index, List<TypeVariable> typeParameterTypeDescriptors) {
      List<TypeVariable> newTypeParameterTypeDescriptors =
          new ArrayList<>(getTypeParameterTypeDescriptors());
      newTypeParameterTypeDescriptors.addAll(index, typeParameterTypeDescriptors);
      return setTypeParameterTypeDescriptors(newTypeParameterTypeDescriptors);
    }

    public abstract ImmutableList<TypeVariable> getTypeParameterTypeDescriptors();

    @CanIgnoreReturnValue
    public Builder updateParameterTypeDescriptors(TypeDescriptor... parameterTypeDescriptors) {
      return updateParameterTypeDescriptors(Arrays.asList(parameterTypeDescriptors));
    }

    @CanIgnoreReturnValue
    public Builder updateParameterTypeDescriptors(List<TypeDescriptor> parameterTypeDescriptors) {
      return setParameterDescriptors(
          Streams.zip(
                  getParameterDescriptors().stream(),
                  parameterTypeDescriptors.stream(),
                  (pd, td) -> pd.toBuilder().setTypeDescriptor(td).build())
              .collect(toImmutableList()));
    }

    @CanIgnoreReturnValue
    public Builder addParameterDescriptors(int index, ParameterDescriptor... parameterDescriptors) {
      return addParameterDescriptors(index, Arrays.asList(parameterDescriptors));
    }

    @CanIgnoreReturnValue
    public Builder addParameterDescriptors(
        int index, Collection<ParameterDescriptor> parameterDescriptors) {
      List<ParameterDescriptor> newParameterDescriptors =
          new ArrayList<>(getParameterDescriptors());
      newParameterDescriptors.addAll(index, parameterDescriptors);
      return setParameterDescriptors(newParameterDescriptors);
    }

    @CanIgnoreReturnValue
    public Builder removeParameterTypeDescriptors() {
      return setParameterDescriptors();
    }

    @CanIgnoreReturnValue
    public abstract Builder setThrownTypeDescriptors(
        ImmutableList<TypeDescriptor> thrownTypeDescriptors);

    public abstract ImmutableList<TypeDescriptor> getTypeArgumentTypeDescriptors();

    public abstract Builder setTypeArgumentTypeDescriptors(List<TypeDescriptor> typeArguments);

    @CanIgnoreReturnValue
    public Builder addTypeArgumentTypeDescriptors(
        int index, TypeDescriptor... typeArgumentTypeDescriptors) {
      return addTypeArgumentTypeDescriptors(index, Arrays.asList(typeArgumentTypeDescriptors));
    }

    @CanIgnoreReturnValue
    public Builder addTypeArgumentTypeDescriptors(
        int index, List<TypeDescriptor> typeArgumentTypeDescriptors) {
      List<TypeDescriptor> newTypeArgumentTypeDescriptors =
          new ArrayList<>(getTypeArgumentTypeDescriptors());
      newTypeArgumentTypeDescriptors.addAll(index, typeArgumentTypeDescriptors);
      return setTypeArgumentTypeDescriptors(newTypeArgumentTypeDescriptors);
    }

    public abstract ImmutableList<ParameterDescriptor> getParameterDescriptors();

    public ImmutableList<TypeDescriptor> getParameterTypeDescriptors() {
      return getParameterDescriptors().stream()
          .map(ParameterDescriptor::getTypeDescriptor)
          .collect(toImmutableList());
    }

    @CanIgnoreReturnValue
    public Builder setParameterDescriptors(ParameterDescriptor... parameterDescriptors) {
      return setParameterDescriptors(Arrays.asList(parameterDescriptors));
    }

    public abstract Builder setParameterDescriptors(
        Iterable<ParameterDescriptor> parameterDescriptors);

    public abstract Builder setParameterDescriptors(
        ImmutableList<ParameterDescriptor> parameterDescriptors);

    @CanIgnoreReturnValue
    public Builder removeParameterOptionality() {
      return setParameterDescriptors(
          getParameterDescriptors().stream()
              .map(JsInteropAstUtils::removeParameterOptionality)
              .collect(toImmutableList()));
    }

    @CanIgnoreReturnValue
    public Builder setDeclarationDescriptor(MethodDescriptor declarationMethodDescriptor) {
      return setDeclarationDescriptorOrNullIfSelf(declarationMethodDescriptor);
    }

    // Accessors to support validation, default construction and custom setters.
    abstract Builder setDeclarationDescriptorOrNullIfSelf(
        MethodDescriptor declarationMethodDescriptor);

    abstract MethodDescriptor getDeclarationDescriptorOrNullIfSelf();

    abstract boolean isConstructor();

    abstract boolean isAbstract();

    abstract boolean isNative();

    abstract MethodDescriptor autoBuild();

    @SuppressWarnings("ReferenceEquality")
    public MethodDescriptor build() {
      if (isConstructor()) {
        setReturnTypeDescriptor(getEnclosingTypeDescriptor().toNonNullable());
        setName(CONSTRUCTOR_METHOD_NAME);
      }

      boolean isJsOverlay =
          getOriginalJsInfoInternal() != null
              ? getOriginalJsInfoInternal().isJsOverlay()
              : hasAnnotation("jsinterop.annotations.JsOverlay");

      boolean isNative =
          isNative()
              || (!isJsOverlay
                  && getEnclosingTypeDescriptor().isNative()
                  && (isAbstract() || isConstructor()));
      setNative(isNative);

      if (getDeclarationDescriptorOrNullIfSelf() == null) {
        // Use a canonical version of the enclosing type descriptor in method declarations.
        setEnclosingTypeDescriptor(getEnclosingTypeDescriptor().getDeclarationDescriptor());
        setTypeArgumentTypeDescriptors(ImmutableList.of());
      }

      MethodDescriptor methodDescriptor = autoBuild();
      MethodDescriptor internedMethodDescriptor = interner.intern(methodDescriptor);

      if (VERIFY_AST && internedMethodDescriptor == methodDescriptor) {
        // This method descriptor is seen for the first time, make sure that it has been constructed
        // properly.
        checkState(
            !methodDescriptor.isDeclaration()
                || methodDescriptor.getTypeArgumentTypeDescriptors().isEmpty());

        var typeArgumentCount = methodDescriptor.getTypeArgumentTypeDescriptors().size();
        var typeParameterCount =
            methodDescriptor.getDeclarationDescriptor().getTypeParameterTypeDescriptors().size();
        checkState(typeArgumentCount == 0 || typeArgumentCount == typeParameterCount);

        // Bridge methods cannot be abstract nor native,
        checkState(
            !methodDescriptor.isGeneralizingBridge()
                || (!methodDescriptor.isAbstract() || !methodDescriptor.isNative()));
        // Bridge methods have to be marked synthetic,
        checkState(!methodDescriptor.isGeneralizingBridge() || methodDescriptor.isSynthetic());

        // Static methods cannot be abstract
        checkState(!methodDescriptor.isStatic() || !methodDescriptor.isAbstract());

        // Default methods can not be static.
        checkState(!methodDescriptor.isDefaultMethod() || !methodDescriptor.isStatic());

        // Default methods can not be constructors.
        checkState(!methodDescriptor.isDefaultMethod() || !methodDescriptor.isConstructor());

        // Default methods can not be bridges.
        checkState(!methodDescriptor.isDefaultMethod() || !methodDescriptor.isAbstract());

        // Default methods can not be abstract.
        checkState(!methodDescriptor.isDefaultMethod() || !methodDescriptor.isGeneralizingBridge());

        // JsAsync local function are not supported yet.
        checkState(!methodDescriptor.isLocalFunction() || !methodDescriptor.isJsAsync());

        // Default methods can only be in interfaces.
        checkState(
            !methodDescriptor.isDefaultMethod()
                || methodDescriptor.getEnclosingTypeDescriptor().isInterface());

        // At most 1 varargs parameter.
        checkState(
            methodDescriptor.getParameterDescriptors().stream()
                    .filter(ParameterDescriptor::isVarargs)
                    .count()
                <= 1);

        // varargs parameter is the last one.
        checkState(
            !methodDescriptor.isVarargs()
                || Iterables.getLast(methodDescriptor.getParameterDescriptors()).isVarargs());

        // Optional parameters must be trailing.
        checkState(
            methodDescriptor.getParameterDescriptors().stream()
                .dropWhile(not(ParameterDescriptor::isOptional))
                .allMatch(ParameterDescriptor::isOptional));

        checkState(
            methodDescriptor.getTypeParameterTypeDescriptors().stream()
                .map(TypeVariable::getNullabilityAnnotation)
                .allMatch(Predicate.isEqual(NullabilityAnnotation.NONE)));

        // Check that the properties of the declaration descriptor are consistent with those
        // of the method descriptor itself.
        checkDeclarationDescriptor(methodDescriptor);
      }
      return internedMethodDescriptor;
    }

    private static void checkDeclarationDescriptor(MethodDescriptor methodDescriptor) {
      if (methodDescriptor.isDeclaration()) {
        return;
      }

      MethodDescriptor declaration = methodDescriptor.getDeclarationDescriptor();
      checkState(declaration.isDeclaration());

      checkState(
          declaration
              .getEnclosingTypeDescriptor()
              .isSameBaseType(methodDescriptor.getEnclosingTypeDescriptor()));

      checkState(methodDescriptor.getName().equals(declaration.getName()));
      checkState(
          Objects.equals(
              methodDescriptor.getKotlinOverrideName(), declaration.getKotlinOverrideName()));

      checkState(methodDescriptor.isConstructor() == declaration.isConstructor());
      // TODO(b/159983149): Uncomment when fixed.
      // checkState(methodDescriptor.isAbstract() == declaration.isAbstract());
      // checkState(methodDescriptor.isNative() == declaration.isNative());
      checkState(methodDescriptor.isDefaultMethod() == declaration.isDefaultMethod());
      checkState(methodDescriptor.isFinal() == declaration.isFinal());
      checkState(methodDescriptor.isLocalFunction() == declaration.isLocalFunction());
      checkState(methodDescriptor.isStatic() == declaration.isStatic());
      checkState(
          declaration.getParameterTypeDescriptors().size()
              == methodDescriptor.getParameterTypeDescriptors().size());
      checkState(
          declaration.getReturnTypeDescriptor().isPrimitive()
              == methodDescriptor.getReturnTypeDescriptor().isPrimitive());

      checkState(
          !methodDescriptor.isGeneralizingBridge()
              || methodDescriptor.isJsMethod() == methodDescriptor.getBridgeOrigin().isJsMethod());
    }

    private static final ThreadLocalInterner<MethodDescriptor> interner =
        new ThreadLocalInterner<>();
  }
}
