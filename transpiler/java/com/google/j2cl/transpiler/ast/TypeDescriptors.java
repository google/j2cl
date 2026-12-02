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
import static com.google.common.collect.ImmutableList.toImmutableList;
import static java.util.Arrays.stream;
import static java.util.stream.Collectors.joining;

import com.google.common.base.Splitter;
import com.google.common.collect.BiMap;
import com.google.common.collect.HashBiMap;
import com.google.common.collect.ImmutableList;
import com.google.common.collect.ImmutableMap;
import com.google.common.collect.Iterables;
import com.google.j2cl.transpiler.ast.TypeDeclaration.Kind;
import com.google.j2cl.transpiler.ast.TypeDeclaration.Origin;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;
import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import javax.annotation.Nullable;

/** Utility class holding type descriptors that need to be referenced directly. */
@SuppressWarnings("ReferenceEquality")
public class TypeDescriptors {
  // Boxed types.
  public DeclaredTypeDescriptor javaLangBoolean;
  public DeclaredTypeDescriptor javaLangByte;
  public DeclaredTypeDescriptor javaLangCharacter;
  public DeclaredTypeDescriptor javaLangDouble;
  public DeclaredTypeDescriptor javaLangFloat;
  public DeclaredTypeDescriptor javaLangInteger;
  public DeclaredTypeDescriptor javaLangLong;
  public DeclaredTypeDescriptor javaLangShort;
  public DeclaredTypeDescriptor javaLangVoid;

  @QualifiedBinaryName("java.lang.CharSequence")
  public DeclaredTypeDescriptor javaLangCharSequence;

  public DeclaredTypeDescriptor javaLangClass;
  public DeclaredTypeDescriptor javaLangCloneable;
  public DeclaredTypeDescriptor javaLangComparable;
  public DeclaredTypeDescriptor javaLangEnum;
  public DeclaredTypeDescriptor javaLangIterable;

  public DeclaredTypeDescriptor javaLangAnnotationAnnotation;

  @QualifiedBinaryName("java.lang.NullPointerException")
  public DeclaredTypeDescriptor javaLangNullPointerException;

  @QualifiedBinaryName("java.lang.AssertionError")
  public DeclaredTypeDescriptor javaLangAssertionError;

  public DeclaredTypeDescriptor javaLangNumber;
  public DeclaredTypeDescriptor javaLangObject;
  public DeclaredTypeDescriptor javaLangRunnable;
  public DeclaredTypeDescriptor javaLangString;

  public DeclaredTypeDescriptor javaLangThrowable;

  public DeclaredTypeDescriptor javaLangRecord;

  public DeclaredTypeDescriptor javaUtilArrays;
  public DeclaredTypeDescriptor javaUtilObjects;
  public DeclaredTypeDescriptor javaUtilList;
  public DeclaredTypeDescriptor javaUtilSet;
  public DeclaredTypeDescriptor javaUtilMap;

  public DeclaredTypeDescriptor javaIoSerializable;

  @Nullable
  @QualifiedBinaryName("javaemul.internal.WasmArray")
  public DeclaredTypeDescriptor javaemulInternalWasmArray;

  @Nullable
  @QualifiedBinaryName("javaemul.internal.WasmArray$OfByte")
  public DeclaredTypeDescriptor javaemulInternalWasmArrayOfByte;

  @Nullable
  @QualifiedBinaryName("javaemul.internal.WasmArray$OfShort")
  public DeclaredTypeDescriptor javaemulInternalWasmArrayOfShort;

  @Nullable
  @QualifiedBinaryName("javaemul.internal.WasmArray$OfChar")
  public DeclaredTypeDescriptor javaemulInternalWasmArrayOfChar;

  @Nullable
  @QualifiedBinaryName("javaemul.internal.WasmArray$OfInt")
  public DeclaredTypeDescriptor javaemulInternalWasmArrayOfInt;

  @Nullable
  @QualifiedBinaryName("javaemul.internal.WasmArray$OfLong")
  public DeclaredTypeDescriptor javaemulInternalWasmArrayOfLong;

  @Nullable
  @QualifiedBinaryName("javaemul.internal.WasmArray$OfFloat")
  public DeclaredTypeDescriptor javaemulInternalWasmArrayOfFloat;

  @Nullable
  @QualifiedBinaryName("javaemul.internal.WasmArray$OfDouble")
  public DeclaredTypeDescriptor javaemulInternalWasmArrayOfDouble;

  @Nullable
  @QualifiedBinaryName("javaemul.internal.WasmArray$OfBoolean")
  public DeclaredTypeDescriptor javaemulInternalWasmArrayOfBoolean;

  @Nullable
  @QualifiedBinaryName("javaemul.internal.WasmArray$OfObject")
  public DeclaredTypeDescriptor javaemulInternalWasmArrayOfObject;

  @Nullable public DeclaredTypeDescriptor javaemulInternalAsserts;

  @Nullable
  @QualifiedBinaryName("javaemul.internal.J2clSealedTypeMarker")
  public DeclaredTypeDescriptor javaemulInternalSealedTypeMarker;

  @Nullable
  @QualifiedBinaryName("javaemul.internal.ValueType")
  public DeclaredTypeDescriptor javaemulInternalValueType;

  @Nullable
  @QualifiedBinaryName("javaemul.internal.InternalPreconditions")
  public DeclaredTypeDescriptor javaemulInternalPreconditions;

  @Nullable
  @QualifiedBinaryName("javaemul.internal.InternalPreconditions$NativeType")
  public DeclaredTypeDescriptor javaemulInternalPreconditionsNativeType;

  @Nullable public DeclaredTypeDescriptor javaemulInternalPrimitives;
  @Nullable public DeclaredTypeDescriptor javaemulInternalEnums;

  @Nullable
  @QualifiedBinaryName("javaemul.internal.Enums$BoxedLightEnum")
  public DeclaredTypeDescriptor javaemulInternalBoxedLightEnum;

  @Nullable
  @QualifiedBinaryName("javaemul.internal.Enums$BoxedComparableLightEnum")
  public DeclaredTypeDescriptor javaemulInternalBoxedComparableLightEnum;

  @Nullable
  @QualifiedBinaryName("javaemul.internal.Enums$OrdinalLightEnum")
  public DeclaredTypeDescriptor javaemulInternalOrdinalLightEnum;

  @Nullable
  @QualifiedBinaryName("javaemul.internal.Enums$IntLightEnum")
  public DeclaredTypeDescriptor javaemulInternalIntLightEnum;

  @Nullable
  @QualifiedBinaryName("javaemul.internal.Enums$StringLightEnum")
  public DeclaredTypeDescriptor javaemulInternalStringLightEnum;

  @Nullable public DeclaredTypeDescriptor javaemulInternalConstructor;
  @Nullable public DeclaredTypeDescriptor javaemulInternalPlatform;
  @Nullable public DeclaredTypeDescriptor javaemulInternalExceptions;

  @Nullable
  @QualifiedBinaryName("javaemul.internal.Ref")
  public DeclaredTypeDescriptor javaemulInternalRef;

  @Nullable
  @QualifiedBinaryName("javaemul.internal.JsUtils")
  public DeclaredTypeDescriptor javaemulInternalJsUtils;

  @Nullable
  @QualifiedBinaryName("javaemul.internal.WasmExtern")
  public DeclaredTypeDescriptor javaemulInternalWasmExtern;

  @Nullable
  @QualifiedBinaryName("javaemul.internal.WasmFuncref")
  public DeclaredTypeDescriptor javaemulInternalWasmFuncref;

  @Nullable
  @QualifiedBinaryName("javaemul.internal.JsFunctionAdaptor")
  public DeclaredTypeDescriptor javaemulInternalJsFunctionAdaptor;

  public ArrayTypeDescriptor javaLangObjectArray;

  // Common browser native types.
  public final DeclaredTypeDescriptor nativeFunction = createGlobalNativeTypeDescriptor("Function");
  public final DeclaredTypeDescriptor nativeObject = createGlobalNativeTypeDescriptor("Object");
  public final DeclaredTypeDescriptor nativeArray = createGlobalNativeTypeDescriptor("Array");
  public final DeclaredTypeDescriptor nativeError = createGlobalNativeTypeDescriptor("Error");
  public final DeclaredTypeDescriptor nativeTypeError =
      createGlobalNativeTypeDescriptor("TypeError");

  // Kotlin-specific types
  @Nullable
  @QualifiedBinaryName("kotlin.coroutines.Continuation")
  public DeclaredTypeDescriptor kotlinCoroutinesContinuation;

  @Nullable
  @QualifiedBinaryName("kotlin.Unit")
  public DeclaredTypeDescriptor kotlinUnit;

  @Nullable
  @QualifiedBinaryName("kotlin.jvm.internal.NothingStub")
  public DeclaredTypeDescriptor kotlinNothing;

  @Nullable public DeclaredTypeDescriptor kotlinJvmInternalIntrinsics;

  @Nullable
  @QualifiedBinaryName("kotlin.jvm.internal.MutableKProperty0Impl")
  public DeclaredTypeDescriptor kotlinJvmInternalMutableKProperty0Impl;

  @Nullable
  @QualifiedBinaryName("kotlin.jvm.internal.MutableKProperty1Impl")
  public DeclaredTypeDescriptor kotlinJvmInternalMutableKProperty1Impl;

  @Nullable
  @QualifiedBinaryName("kotlin.jvm.internal.LocalVariableKPropertyImpl")
  public DeclaredTypeDescriptor kotlinJvmInternalLocalVariableKPropertyImpl;

  @Nullable
  @QualifiedBinaryName("kotlin.jvm.internal.ReflectionFactory")
  public DeclaredTypeDescriptor kotlinJvmInternalReflectionFactory;

  @Nullable
  @QualifiedBinaryName("javaemul.lang.J2ktMonitor")
  public DeclaredTypeDescriptor javaemulLangJ2ktMonitor;

  /**
   * Global window reference that is the enclosing class of native global methods and properties.
   */
  public final DeclaredTypeDescriptor globalNamespace = createGlobalNativeTypeDescriptor("");

  /** Primitive type descriptors and boxed type descriptors mapping. */
  private final BiMap<PrimitiveTypeDescriptor, DeclaredTypeDescriptor> boxedTypeByPrimitiveType =
      HashBiMap.create();

  private static final ThreadLocal<TypeDescriptors> typeDescriptors = new ThreadLocal<>();

  private static void set(TypeDescriptors typeDescriptors) {
    checkState(
        TypeDescriptors.typeDescriptors.get() == null,
        "TypeDescriptors has already been initialized and cannot be reassigned.");
    TypeDescriptors.typeDescriptors.set(typeDescriptors);
  }

  public static TypeDescriptors get() {
    checkState(isInitialized(), "TypeDescriptors must be initialized before access.");
    return typeDescriptors.get();
  }

  public static boolean isInitialized() {
    return typeDescriptors.get() != null;
  }

  public static TypeVariable getUnknownType() {
    return TypeVariable.createWildcard();
  }

  static DeclaredTypeDescriptor getBoxTypeFromPrimitiveType(PrimitiveTypeDescriptor primitiveType) {
    return get().boxedTypeByPrimitiveType.get(primitiveType);
  }

  static PrimitiveTypeDescriptor getPrimitiveTypeFromBoxType(TypeDescriptor boxType) {
    return get().boxedTypeByPrimitiveType.inverse().get(boxType.toNullable());
  }

  private final Map<String, DeclaredTypeDescriptor> typeDescriptorsByBinaryName = new HashMap<>();

  public static DeclaredTypeDescriptor getTypeDescriptor(String qualifiedBinaryName) {
    return get().getTypeDescriptor(qualifiedBinaryName, /* optional= */ false);
  }

  @Nullable
  private DeclaredTypeDescriptor getTypeDescriptor(String qualifiedBinaryName, boolean optional) {
    DeclaredTypeDescriptor type = typeDescriptorsByBinaryName.get(qualifiedBinaryName);
    if (type == null) {
      // All type descriptors loaded lazily must be resolvable.
      type = typeDescriptorResolver.apply(qualifiedBinaryName);
      if (optional && type == null) {
        return null;
      }
      typeDescriptorsByBinaryName.put(qualifiedBinaryName, checkNotNull(type));
    }
    return type;
  }

  public static boolean isBoxedType(TypeDescriptor typeDescriptor) {
    return get()
            .boxedTypeByPrimitiveType
            .containsValue(typeDescriptor.toRawTypeDescriptor().toNullable())
        && !isJavaLangVoid(typeDescriptor);
  }

  public static boolean isNonVoidPrimitiveType(TypeDescriptor typeDescriptor) {
    return typeDescriptor.isPrimitive() && !isPrimitiveVoid(typeDescriptor);
  }

  public static boolean isBoxedBooleanOrDoubleOrLong(TypeDescriptor typeDescriptor) {
    return TypeDescriptors.isJavaLangBoolean(typeDescriptor)
        || TypeDescriptors.isJavaLangDouble(typeDescriptor)
        || TypeDescriptors.isJavaLangLong(typeDescriptor);
  }

  public static boolean isPrimitiveBoolean(TypeDescriptor typeDescriptor) {
    return typeDescriptor == PrimitiveTypes.BOOLEAN;
  }

  public static boolean isPrimitiveByte(TypeDescriptor typeDescriptor) {
    return typeDescriptor == PrimitiveTypes.BYTE;
  }

  public static boolean isPrimitiveChar(TypeDescriptor typeDescriptor) {
    return typeDescriptor == PrimitiveTypes.CHAR;
  }

  public static boolean isPrimitiveDouble(TypeDescriptor typeDescriptor) {
    return typeDescriptor == PrimitiveTypes.DOUBLE;
  }

  public static boolean isPrimitiveFloat(TypeDescriptor typeDescriptor) {
    return typeDescriptor == PrimitiveTypes.FLOAT;
  }

  public static boolean isPrimitiveFloatOrDouble(TypeDescriptor typeDescriptor) {
    return isPrimitiveFloat(typeDescriptor) || isPrimitiveDouble(typeDescriptor);
  }

  public static boolean isPrimitiveInt(TypeDescriptor typeDescriptor) {
    return typeDescriptor == PrimitiveTypes.INT;
  }

  public static boolean isPrimitiveLong(TypeDescriptor typeDescriptor) {
    return typeDescriptor == PrimitiveTypes.LONG;
  }

  public static boolean isPrimitiveShort(TypeDescriptor typeDescriptor) {
    return typeDescriptor == PrimitiveTypes.SHORT;
  }

  public static boolean isPrimitiveVoid(TypeDescriptor typeDescriptor) {
    return typeDescriptor == PrimitiveTypes.VOID;
  }

  public static boolean isPrimitiveBooleanOrDoubleOrLong(TypeDescriptor typeDescriptor) {
    return isPrimitiveBoolean(typeDescriptor)
        || isPrimitiveDouble(typeDescriptor)
        || isPrimitiveLong(typeDescriptor);
  }

  public static boolean isJavaLangObject(TypeDescriptor typeDescriptor) {
    return typeDescriptor.isSameBaseType(get().javaLangObject);
  }

  public static boolean isJavaLangString(TypeDescriptor typeDescriptor) {
    return typeDescriptor.isSameBaseType(get().javaLangString);
  }

  public static boolean isJavaLangByte(TypeDescriptor typeDescriptor) {
    return typeDescriptor.isSameBaseType(get().javaLangByte);
  }

  public static boolean isJavaLangShort(TypeDescriptor typeDescriptor) {
    return typeDescriptor.isSameBaseType(get().javaLangShort);
  }

  public static boolean isJavaLangInteger(TypeDescriptor typeDescriptor) {
    return typeDescriptor.isSameBaseType(get().javaLangInteger);
  }

  public static boolean isJavaLangCharacter(TypeDescriptor typeDescriptor) {
    return typeDescriptor.isSameBaseType(get().javaLangCharacter);
  }

  public static boolean isJavaLangLong(TypeDescriptor typeDescriptor) {
    return typeDescriptor.isSameBaseType(get().javaLangLong);
  }

  public static boolean isJavaLangFloat(TypeDescriptor typeDescriptor) {
    return typeDescriptor.isSameBaseType(get().javaLangFloat);
  }

  public static boolean isJavaLangDouble(TypeDescriptor typeDescriptor) {
    return typeDescriptor.isSameBaseType(get().javaLangDouble);
  }

  public static boolean isJavaLangBoolean(TypeDescriptor typeDescriptor) {
    return typeDescriptor.isSameBaseType(get().javaLangBoolean);
  }

  public static boolean isJavaLangVoid(TypeDescriptor typeDescriptor) {
    return typeDescriptor.isSameBaseType(get().javaLangVoid);
  }

  public static boolean isJavaLangComparable(TypeDescriptor typeDescriptor) {
    return typeDescriptor.isSameBaseType(get().javaLangComparable);
  }

  public static boolean isJavaLangCharSequence(TypeDescriptor typeDescriptor) {
    return typeDescriptor.isSameBaseType(get().javaLangCharSequence);
  }

  public static boolean isJavaLangNumber(TypeDescriptor typeDescriptor) {
    return typeDescriptor.isSameBaseType(get().javaLangNumber);
  }

  public static boolean isJavaLangClass(TypeDescriptor typeDescriptor) {
    return typeDescriptor.isSameBaseType(get().javaLangClass);
  }

  public static boolean isJavaIoSerializable(TypeDescriptor typeDescriptor) {
    return typeDescriptor.isSameBaseType(get().javaIoSerializable);
  }

  public static boolean isJavaLangCloneable(TypeDescriptor typeDescriptor) {
    return typeDescriptor.isSameBaseType(get().javaLangCloneable);
  }

  public static boolean isJavaLangEnum(TypeDescriptor typeDescriptor) {
    return typeDescriptor.isSameBaseType(get().javaLangEnum);
  }

  public static boolean isJavaLangRecord(TypeDescriptor typeDescriptor) {
    return typeDescriptor.isSameBaseType(get().javaLangRecord);
  }

  public static boolean isJavaLangAnnotationAnnotation(TypeDescriptor typeDescriptor) {
    return typeDescriptor.isSameBaseType(get().javaLangAnnotationAnnotation);
  }

  public static boolean isJavaLangIterable(TypeDescriptor typeDescriptor) {
    return typeDescriptor.isSameBaseType(get().javaLangIterable);
  }

  public static boolean isJavaLangThrowable(TypeDescriptor typeDescriptor) {
    return typeDescriptor.isSameBaseType(get().javaLangThrowable);
  }

  public static boolean isKotlinUnit(TypeDescriptor typeDescriptor) {
    return typeDescriptor.isSameBaseType(get().kotlinUnit);
  }

  public static boolean isKotlinNothing(TypeDescriptor typeDescriptor) {
    return typeDescriptor.isSameBaseType(get().kotlinNothing);
  }

  public static boolean isNumericPrimitive(TypeDescriptor typeDescriptor) {
    return typeDescriptor.isPrimitive()
        && !isPrimitiveBoolean(typeDescriptor)
        && !isPrimitiveVoid(typeDescriptor);
  }

  public static boolean isIntegralPrimitiveType(TypeDescriptor typeDescriptor) {
    return isPrimitiveShort(typeDescriptor)
        || isPrimitiveByte(typeDescriptor)
        || isPrimitiveChar(typeDescriptor)
        || isPrimitiveInt(typeDescriptor)
        || isPrimitiveLong(typeDescriptor);
  }

  public static boolean isBoxedOrPrimitiveType(TypeDescriptor typeDescriptor) {
    return isBoxedType(typeDescriptor) || isNonVoidPrimitiveType(typeDescriptor);
  }

  public static boolean isBoxedTypeAsJsPrimitives(TypeDescriptor typeDescriptor) {
    return isBoxedBooleanOrDoubleOrLong(typeDescriptor)
        || isJavaLangString(typeDescriptor)
        || isJavaLangVoid(typeDescriptor);
  }

  /**
   * Returns true if {@code typeDescriptor} is a supertype (other than {@code Object}) of a boxed
   * type represented as a JS primitive.
   */
  public static boolean isSupertypeOfBoxedTypeAsJsPrimitives(TypeDescriptor typeDescriptor) {
    return isJavaLangComparable(typeDescriptor)
        || isJavaLangCharSequence(typeDescriptor)
        || isJavaLangNumber(typeDescriptor)
        || isJavaIoSerializable(typeDescriptor);
  }

  public static boolean isNonBoxedReferenceType(TypeDescriptor typeDescriptor) {
    return !typeDescriptor.isPrimitive() && !isBoxedType(typeDescriptor);
  }

  public static boolean isBoxedEnum(TypeDescriptor typeDescriptor) {
    return typeDescriptor.isSameBaseType(TypeDescriptors.get().javaemulInternalBoxedLightEnum)
        || typeDescriptor.isSameBaseType(
            TypeDescriptors.get().javaemulInternalBoxedComparableLightEnum);
  }

  public static boolean isWasmArrayOrSubtype(TypeDescriptor typeDescriptor) {
    if (typeDescriptor instanceof DeclaredTypeDescriptor) {
      if (get().javaemulInternalWasmArray.isSameBaseType(typeDescriptor)) {
        return true;
      }
      return isWasmArraySubtype(typeDescriptor);
    }
    return false;
  }

  public static boolean isWasmArraySubtype(TypeDescriptor typeDescriptor) {
    if (typeDescriptor instanceof DeclaredTypeDescriptor descriptor) {
      DeclaredTypeDescriptor superTypeDescriptor = descriptor.getSuperTypeDescriptor();
      return get().javaemulInternalWasmArray.isSameBaseType(superTypeDescriptor);
    }
    return false;
  }

  public static boolean isWasmFuncref(TypeDescriptor typeDescriptor) {
    return typeDescriptor.isSameBaseType(get().javaemulInternalWasmFuncref);
  }

  public static TypeDescriptor getEnumBoxType(TypeDescriptor typeDescriptor) {
    checkState(AstUtils.isBoxableJsEnumType(typeDescriptor));
    TypeDescriptor boxType =
        typeDescriptor.getJsEnumInfo().supportsComparable()
            ? TypeDescriptors.get().javaemulInternalBoxedComparableLightEnum
            : TypeDescriptors.get().javaemulInternalBoxedLightEnum;
    TypeDescriptor specializedType =
        boxType.specializeTypeVariables(
            ImmutableMap.of(
                Iterables.getOnlyElement(boxType.getAllTypeVariables()), typeDescriptor));
    return typeDescriptor.canBeNull() ? specializedType : specializedType.toNonNullable();
  }

  /** Gets the type descriptor representing a native string. */
  // TODO(b/257574608): This can be refactored along with improvements to well-known types.
  public static TypeDescriptor getNativeStringType() {
    // NativeString is not visible on all frontends so get it from a String method instead of
    // returning a cached value.
    return RuntimeMethods.getJsStringFromStringMethod().getReturnTypeDescriptor();
  }

  static Function<TypeVariable, ? extends TypeDescriptor> mappingFunctionFromMap(
      Map<TypeVariable, TypeDescriptor> replacingTypeDescriptorByTypeVariable) {
    return replacingTypeDescriptorByTypeVariable.isEmpty()
        ? Function.identity()
        : typeDescriptor ->
            replacingTypeDescriptorByTypeVariable.getOrDefault(typeDescriptor, typeDescriptor);
  }

  /** Holds the bootstrap types. */
  @SuppressWarnings("ImmutableEnumChecker")
  public enum BootstrapType {
    OBJECTS("vmbootstrap", "Objects"),
    COMPARABLES("vmbootstrap", "Comparables"),
    CHAR_SEQUENCES("vmbootstrap", "CharSequences"),
    NUMBERS("vmbootstrap", "Numbers"),
    ARRAYS("vmbootstrap", "Arrays"),
    CASTS("vmbootstrap", "Casts"),
    LONG_UTILS("vmbootstrap", "LongUtils"),
    JAVA_SCRIPT_OBJECT("vmbootstrap", "JavaScriptObject"),
    JAVA_SCRIPT_INTERFACE("vmbootstrap", "JavaScriptInterface"),
    JAVA_SCRIPT_FUNCTION("vmbootstrap", "JavaScriptFunction"),
    NATIVE_EQUALITY("nativebootstrap", "Equality"),
    NATIVE_UTIL("nativebootstrap", "Util"),
    NATIVE_LONG("goog.math", "Long");

    private final DeclaredTypeDescriptor typeDescriptor;

    BootstrapType(String namespace, String name) {
      this.typeDescriptor = createSyntheticTypeDescriptor(Kind.CLASS, namespace, name);
    }

    public DeclaredTypeDescriptor getDescriptor() {
      return typeDescriptor;
    }

    public TypeDeclaration getDeclaration() {
      return typeDescriptor.getTypeDeclaration();
    }
  }

  public static DeclaredTypeDescriptor createPrimitiveMetadataTypeDescriptor(
      PrimitiveTypeDescriptor primitiveTypeDescriptor) {
    // Prepend "$" so that internal aliases start with "$".
    return createSyntheticTypeDescriptor(
        Kind.CLASS,
        "javaemul.internal.primitives",
        "$" + primitiveTypeDescriptor.getSimpleSourceName());
  }

  public static DeclaredTypeDescriptor createGlobalNativeTypeDescriptor(
      String jsName, TypeDescriptor... typeArgumentDescriptors) {
    return createNativeTypeDescriptor(JsUtils.JS_PACKAGE_GLOBAL, jsName, typeArgumentDescriptors);
  }

  static DeclaredTypeDescriptor createNativeTypeDescriptor(
      String jsNamespace, String className, TypeDescriptor... typeArgumentDescriptors) {
    return createSyntheticTypeDescriptor(
        Kind.INTERFACE, jsNamespace, className, typeArgumentDescriptors);
  }

  /**
   * Returns a TypeDescriptor that is not related to Java classes.
   *
   * <p>Used to synthesize type descriptors to Bootstrap types and native JS types.
   */
  private static DeclaredTypeDescriptor createSyntheticTypeDescriptor(
      Kind kind, String jsNamespace, String className, TypeDescriptor... typeArgumentDescriptors) {

    return TypeDeclaration.builder()
        .setClassComponents(className)
        // Mark bootstrap classes as non native so that the goog.require doesn't reference
        // overlay.
        .setAnnotations(
            !isBootstrapNamespace(jsNamespace)
                ? ImmutableList.of(
                    Annotation.builderFrom("jsinterop.annotations.JsType")
                        .addValue("isNative", BooleanLiteral.get(true))
                        .addValue("namespace", new StringLiteral(jsNamespace))
                        .build())
                : ImmutableList.of())
        .setPackage(getSyntheticPackage(jsNamespace))
        // Synthetic type declarations do not need to have type variables.
        // TODO(b/63118697): Make sure declarations are consistent with descriptor w.r.t
        // type parameters.
        .setTypeParameterDescriptors(ImmutableList.of())
        .setVisibility(Visibility.PUBLIC)
        .setKind(kind)
        .setOrigin(Origin.SYNTHETIC)
        .build()
        .toDescriptor(Arrays.asList(typeArgumentDescriptors));
  }

  private static boolean isBootstrapNamespace(String jsNamespace) {
    String topNamespace = Iterables.get(Splitter.on('.').split(jsNamespace), 0);
    return topNamespace.equals("vmbootstrap")
        || topNamespace.equals("nativebootstrap")
        || topNamespace.equals("javaemul");
  }

  public static boolean isBootstrapNamespace(DeclaredTypeDescriptor typeDescriptor) {
    return isBootstrapNamespace(typeDescriptor.getQualifiedJsName());
  }

  /**
   * Synthesize a package name with an explicit prefix to avoid colliding with existing types. The
   * package name is part of the key for TypeDeclaration, and if two keys collide they will resolve
   * to the same TypeDeclaration creating potential for inconsistencies. The prefix "$synthetic" was
   * chosen to avoid collision with packages in the actual source code.
   */
  private static PackageDeclaration getSyntheticPackage(String jsNamespace) {
    if (!isBootstrapNamespace(jsNamespace)) {
      // Avoid prepending synthetic to our runtime types. Those are not really synthetic. Bootstrap
      // types are handwritten non native types.
      jsNamespace = "$synthetic." + jsNamespace;
    }
    return PackageDeclaration.builder().setName(jsNamespace).build();
  }

  /** Returns the declaration version of {@code typeDescriptors}. */
  public static ImmutableList<DeclaredTypeDescriptor> getDeclarationDescriptors(
      List<DeclaredTypeDescriptor> typeDescriptors) {
    return typeDescriptors.stream()
        .map(DeclaredTypeDescriptor::getDeclarationDescriptor)
        .collect(toImmutableList());
  }

  /** Return java implementation class for an array */
  public static DeclaredTypeDescriptor getWasmArrayType(ArrayTypeDescriptor arrayTypeDescriptor) {
    TypeDescriptor componentTypeDescriptor = arrayTypeDescriptor.getComponentTypeDescriptor();

    if (!componentTypeDescriptor.isPrimitive()) {
      return TypeDescriptors.get().javaemulInternalWasmArrayOfObject;
    }

    return switch (((PrimitiveTypeDescriptor) componentTypeDescriptor).getSimpleSourceName()) {
      case "boolean" -> TypeDescriptors.get().javaemulInternalWasmArrayOfBoolean;
      case "short" -> TypeDescriptors.get().javaemulInternalWasmArrayOfShort;
      case "char" -> TypeDescriptors.get().javaemulInternalWasmArrayOfChar;
      case "byte" -> TypeDescriptors.get().javaemulInternalWasmArrayOfByte;
      case "int" -> TypeDescriptors.get().javaemulInternalWasmArrayOfInt;
      case "long" -> TypeDescriptors.get().javaemulInternalWasmArrayOfLong;
      case "float" -> TypeDescriptors.get().javaemulInternalWasmArrayOfFloat;
      case "double" -> TypeDescriptors.get().javaemulInternalWasmArrayOfDouble;
      default -> throw new AssertionError("Unsupported primitive type: " + componentTypeDescriptor);
    };
  }

  public static void initialize(Function<String, DeclaredTypeDescriptor> typeDescriptorResolver) {
    checkArgument(!isInitialized());
    var typeDescriptors = new TypeDescriptors(typeDescriptorResolver);

    // Load all the well-known types.
    stream(TypeDescriptors.class.getDeclaredFields())
        .sorted(Comparator.comparing(Field::getName))
        .filter(field -> (field.getModifiers() & Modifier.FINAL) == 0)
        .filter(field -> field.getType().equals(DeclaredTypeDescriptor.class))
        .forEach(
            field -> {
              var qualifiedBinaryName = getClassBinaryName(field);
              var optional = field.getDeclaredAnnotation(Nullable.class) != null;
              var typeDescriptor = typeDescriptors.getTypeDescriptor(qualifiedBinaryName, optional);
              try {
                field.set(typeDescriptors, typeDescriptor);
              } catch (IllegalAccessException e) {
                throw new AssertionError("Impossible", e);
              }
            });

    // All the well-known reference types are loaded, add the primitive <-> boxed types mapping.
    for (PrimitiveTypeDescriptor primitiveTypeDescriptor : PrimitiveTypes.TYPES) {
      typeDescriptors.boxedTypeByPrimitiveType.put(
          primitiveTypeDescriptor,
          typeDescriptors.getTypeDescriptor(
              primitiveTypeDescriptor.getBoxedClassName(), /* optional= */ false));
    }
    typeDescriptors.javaLangObjectArray =
        ArrayTypeDescriptor.builder()
            .setComponentTypeDescriptor(typeDescriptors.javaLangObject)
            .build();

    set(typeDescriptors);
  }

  private final Function<String, DeclaredTypeDescriptor> typeDescriptorResolver;

  // Not externally instantiable.
  private TypeDescriptors(Function<String, DeclaredTypeDescriptor> typeDescriptorResolver) {
    this.typeDescriptorResolver = typeDescriptorResolver;
  }

  /**
   * Constructs the class name from the field name, assumes that capital letter split components and
   * that all but the last component is part of the package.
   *
   * <p>This works for most fields, except multiword class names and nested classes.
   */
  private static String getClassBinaryName(Field field) {
    QualifiedBinaryName qualifiedNameAnnotation =
        field.getDeclaredAnnotation(QualifiedBinaryName.class);
    if (qualifiedNameAnnotation != null) {
      return qualifiedNameAnnotation.value();
    }
    List<String> components = Arrays.asList(field.getName().split("(?=\\p{Upper})"));
    return components.subList(0, components.size() - 1).stream()
            .map(String::toLowerCase)
            .collect(joining(".", "", "."))
        + Iterables.getLast(components);
  }

  /** Annotation to declare the actual binary name for the well known type field. */
  @Retention(RetentionPolicy.RUNTIME)
  @Target(ElementType.FIELD)
  @interface QualifiedBinaryName {
    String value();
  }
}
