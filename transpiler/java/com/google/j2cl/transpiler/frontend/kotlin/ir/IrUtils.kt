/*
 * Copyright 2022 Google Inc.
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
@file:Suppress("JAVA_MODULE_DOES_NOT_DEPEND_ON_MODULE")
@file:OptIn(org.jetbrains.kotlin.ir.symbols.UnsafeDuringIrConstructionAPI::class)

package com.google.j2cl.transpiler.frontend.kotlin.ir

import com.google.j2cl.transpiler.ast.JsUtils
import com.google.j2cl.transpiler.ast.TypeDeclaration.Kind
import com.google.j2cl.transpiler.ast.Visibility
import java.util.function.Predicate
import org.jetbrains.kotlin.backend.jvm.InlineClassAbi
import org.jetbrains.kotlin.backend.jvm.JvmBackendContext
import org.jetbrains.kotlin.backend.jvm.JvmLoweredDeclarationOrigin
import org.jetbrains.kotlin.backend.jvm.SpecialBridge
import org.jetbrains.kotlin.backend.jvm.getRequiresMangling
import org.jetbrains.kotlin.backend.jvm.ir.getSingleAbstractMethod
import org.jetbrains.kotlin.builtins.StandardNames.DATA_CLASS_COMPONENT_PREFIX
import org.jetbrains.kotlin.builtins.StandardNames.DATA_CLASS_COPY
import org.jetbrains.kotlin.descriptors.ClassKind
import org.jetbrains.kotlin.descriptors.DescriptorVisibilities
import org.jetbrains.kotlin.descriptors.Modality
import org.jetbrains.kotlin.descriptors.Visibilities
import org.jetbrains.kotlin.descriptors.java.JavaVisibilities
import org.jetbrains.kotlin.ir.IrBuiltIns
import org.jetbrains.kotlin.ir.IrElement
import org.jetbrains.kotlin.ir.declarations.IrClass
import org.jetbrains.kotlin.ir.declarations.IrConstructor
import org.jetbrains.kotlin.ir.declarations.IrDeclaration
import org.jetbrains.kotlin.ir.declarations.IrDeclarationContainer
import org.jetbrains.kotlin.ir.declarations.IrDeclarationOrigin
import org.jetbrains.kotlin.ir.declarations.IrDeclarationParent
import org.jetbrains.kotlin.ir.declarations.IrDeclarationWithName
import org.jetbrains.kotlin.ir.declarations.IrDeclarationWithVisibility
import org.jetbrains.kotlin.ir.declarations.IrEnumEntry
import org.jetbrains.kotlin.ir.declarations.IrField
import org.jetbrains.kotlin.ir.declarations.IrFunction
import org.jetbrains.kotlin.ir.declarations.IrOverridableMember
import org.jetbrains.kotlin.ir.declarations.IrParameterKind
import org.jetbrains.kotlin.ir.declarations.IrProperty
import org.jetbrains.kotlin.ir.declarations.IrSimpleFunction
import org.jetbrains.kotlin.ir.declarations.IrTypeParameter
import org.jetbrains.kotlin.ir.declarations.IrTypeParametersContainer
import org.jetbrains.kotlin.ir.declarations.IrValueParameter
import org.jetbrains.kotlin.ir.declarations.IrVariable
import org.jetbrains.kotlin.ir.expressions.IrAnnotation
import org.jetbrains.kotlin.ir.expressions.IrBreakContinue
import org.jetbrains.kotlin.ir.expressions.IrCall
import org.jetbrains.kotlin.ir.expressions.IrEnumConstructorCall
import org.jetbrains.kotlin.ir.expressions.IrExpression
import org.jetbrains.kotlin.ir.expressions.IrFunctionAccessExpression
import org.jetbrains.kotlin.ir.expressions.IrFunctionExpression
import org.jetbrains.kotlin.ir.expressions.IrFunctionReference
import org.jetbrains.kotlin.ir.expressions.IrLocalDelegatedPropertyReference
import org.jetbrains.kotlin.ir.expressions.IrMemberAccessExpression
import org.jetbrains.kotlin.ir.expressions.IrPropertyReference
import org.jetbrains.kotlin.ir.expressions.IrTypeOperator
import org.jetbrains.kotlin.ir.expressions.IrTypeOperatorCall
import org.jetbrains.kotlin.ir.symbols.IrClassifierSymbol
import org.jetbrains.kotlin.ir.symbols.IrTypeParameterSymbol
import org.jetbrains.kotlin.ir.types.IrSimpleType
import org.jetbrains.kotlin.ir.types.IrStarProjection
import org.jetbrains.kotlin.ir.types.IrType
import org.jetbrains.kotlin.ir.types.IrTypeArgument
import org.jetbrains.kotlin.ir.types.IrTypeProjection
import org.jetbrains.kotlin.ir.types.classOrNull
import org.jetbrains.kotlin.ir.types.classifierOrFail
import org.jetbrains.kotlin.ir.types.classifierOrNull
import org.jetbrains.kotlin.ir.types.defaultType
import org.jetbrains.kotlin.ir.types.extractTypeParameters
import org.jetbrains.kotlin.ir.types.getClass
import org.jetbrains.kotlin.ir.types.impl.buildSimpleType
import org.jetbrains.kotlin.ir.types.impl.makeTypeProjection
import org.jetbrains.kotlin.ir.types.impl.toBuilder
import org.jetbrains.kotlin.ir.types.isArray
import org.jetbrains.kotlin.ir.types.isClassType
import org.jetbrains.kotlin.ir.types.isNullableArray
import org.jetbrains.kotlin.ir.types.isUnit
import org.jetbrains.kotlin.ir.types.typeOrNull
import org.jetbrains.kotlin.ir.util.allOverridden
import org.jetbrains.kotlin.ir.util.allTypeParameters
import org.jetbrains.kotlin.ir.util.classId
import org.jetbrains.kotlin.ir.util.dump
import org.jetbrains.kotlin.ir.util.fqNameWhenAvailable
import org.jetbrains.kotlin.ir.util.hasAnnotation
import org.jetbrains.kotlin.ir.util.isAnnotationClass
import org.jetbrains.kotlin.ir.util.isClass
import org.jetbrains.kotlin.ir.util.isFakeOverride
import org.jetbrains.kotlin.ir.util.isFileClass
import org.jetbrains.kotlin.ir.util.isFromJava
import org.jetbrains.kotlin.ir.util.isInterface
import org.jetbrains.kotlin.ir.util.isKFunction
import org.jetbrains.kotlin.ir.util.isKSuspendFunction
import org.jetbrains.kotlin.ir.util.isLocal
import org.jetbrains.kotlin.ir.util.isObject
import org.jetbrains.kotlin.ir.util.isOverridableOrOverrides
import org.jetbrains.kotlin.ir.util.isPrimitiveArray
import org.jetbrains.kotlin.ir.util.isStatic
import org.jetbrains.kotlin.ir.util.isTopLevel
import org.jetbrains.kotlin.ir.util.isTypeParameter
import org.jetbrains.kotlin.ir.util.nonDispatchArguments
import org.jetbrains.kotlin.ir.util.nonDispatchParameters
import org.jetbrains.kotlin.ir.util.parentAsClass
import org.jetbrains.kotlin.ir.util.parentClassOrNull
import org.jetbrains.kotlin.ir.util.properties
import org.jetbrains.kotlin.ir.util.superTypes
import org.jetbrains.kotlin.ir.visitors.IrVisitorVoid
import org.jetbrains.kotlin.ir.visitors.acceptChildrenVoid
import org.jetbrains.kotlin.load.java.JvmAbi
import org.jetbrains.kotlin.name.FqName
import org.jetbrains.kotlin.name.FqNameUnsafe
import org.jetbrains.kotlin.name.JvmStandardClassIds.JVM_STATIC_FQ_NAME
import org.jetbrains.kotlin.name.Name
import org.jetbrains.kotlin.name.NameUtils
import org.jetbrains.kotlin.types.Variance
import org.jetbrains.org.objectweb.asm.commons.Method

/** Returns the actual function expression from inside a nested type operator. */
fun IrTypeOperatorCall.unfoldExpression(): IrExpression =
  // TODO(b/225955286): Fix to handle the general case.
  argument.let {
    when (it) {
      is IrTypeOperatorCall -> it.unfoldExpression()
      is IrFunctionExpression,
      is IrFunctionReference,
      is IrPropertyReference -> it
      else -> throw IllegalStateException("Unsupported arguments type")
    }
  }

val IrClass.j2clKind: Kind
  get() =
    when (kind) {
      // Enum entry with class body
      ClassKind.ENUM_ENTRY,
      ClassKind.CLASS,
      ClassKind.OBJECT -> Kind.CLASS
      // Kotlin's annotation classes are represented as interfaces in Java.
      ClassKind.ANNOTATION_CLASS,
      ClassKind.INTERFACE -> Kind.INTERFACE
      ClassKind.ENUM_CLASS -> Kind.ENUM
    }

val IrDeclarationWithVisibility.j2clVisibility: Visibility
  get() =
    when (visibility.delegate) {
      // Internal means that the owner is visible inside the kotlin module. When you call
      // kotlin members from java, they are considered as public.
      Visibilities.Public -> Visibility.PUBLIC
      Visibilities.Internal,
      Visibilities.Protected,
      JavaVisibilities.ProtectedAndPackage,
      JavaVisibilities.ProtectedStaticVisibility -> Visibility.PROTECTED
      JavaVisibilities.PackageVisibility -> Visibility.PACKAGE_PRIVATE
      else -> Visibility.PRIVATE
    }

val IrDeclarationContainer.methods: List<IrFunction>
  get() {
    val allMethods =
      declarations.filterIsInstance<IrFunction>().filter { !it.isKotlinStub } + gettersAndSetters
    return if (this is IrClass && isAnnotationClass) {
      // Annotations are transpiled to interfaces (like Kotlin/JVM does), we do not include the
      // ctors in the result set.
      allMethods.filterIsInstance<IrSimpleFunction>()
    } else {
      allMethods
    }
  }

private val IrDeclarationContainer.gettersAndSetters: List<IrFunction>
  get() =
    properties
      // We only care about getter/setters for real properties that have accessors.
      .filter { !it.isKotlinStub && it.hasAccessors }
      .flatMap { sequenceOf(it.getter, it.setter) }
      .filterNotNull()
      .toList()

val IrField?.isJvmField: Boolean
  get() =
    this != null &&
      (hasAnnotation(JvmAbi.JVM_FIELD_ANNOTATION_FQ_NAME) ||
        // const are implicitly behave as @JvmField and Kotlin doesn't allow explicitly setting
        // @JvmField annotation.
        correspondingPropertySymbol?.owner?.isConst == true)

val IrClass.enumEntries: List<IrEnumEntry>
  get() = declarations.filterIsInstance<IrEnumEntry>()

val IrFunction.isPropertyAccessor: Boolean
  get() = this is IrSimpleFunction && correspondingPropertySymbol != null

// TODO(dramaix): This function provides a workaround for accessing arguments of an enum constructor
// call. Callers should eventually be migrated to directly use `call.arguments` or
// `call.nonDispatchArguments`. Any remaining necessary logic should be moved to
// CompilationUnitBuilder.
fun IrFunctionAccessExpression.getArguments(): List<IrExpression> {
  // Enums that take no explicit params don't include the name/ordinal params in the constructor
  // calls. If all the value parameters are null we can simply return.
  if (this is IrEnumConstructorCall && arguments.all { it == null }) {
    return emptyList()
  }

  // Value arguments should never be null at this point as default arguments and varargs have
  // already been lowered.
  return nonDispatchArguments.map { argument ->
    checkNotNull(argument) { "Unexpected null value argument" }
  }
}

val IrMemberAccessExpression<*>.extensionReceiverOrNull: IrExpression?
  get() {
    val ownerAsFunction: IrFunction =
      when (symbol.owner) {
        is IrFunction -> symbol.owner as IrFunction
        is IrProperty ->
          when {
            this is IrPropertyReference -> (getter ?: setter)?.owner
            this is IrLocalDelegatedPropertyReference -> getter.owner
            else -> throw IllegalStateException("Unexpected property reference")
          }
        else -> throw IllegalStateException("Unexpected owner type: ${symbol.owner}")
      } ?: return null

    val extensionReceiverIndex =
      ownerAsFunction.parameters.indexOfFirst { it.kind == IrParameterKind.ExtensionReceiver }
    return if (extensionReceiverIndex >= 0) arguments[extensionReceiverIndex] else null
  }

val IrMemberAccessExpression<*>.extensionReceiverOrFail: IrExpression
  get() = checkNotNull(extensionReceiverOrNull)

val IrFunctionAccessExpression.isSuperCall
  get() = (this as? IrCall)?.superQualifierSymbol != null

// Based on org.jetbrains.kotlin.ir.types.typeConstructorParameters, but we collect type parameters
// defined on parents of anonymous object.
fun IrClass.getAllTypeParameters(): Sequence<IrTypeParameter> =
  generateSequence(this as IrTypeParametersContainer) { current ->
      val parent = current.parent as? IrTypeParametersContainer
      when {
        parent is IrClass && current is IrClass && !current.isInner -> null
        else -> parent
      }
    }
    .flatMap { it.typeParameters }

// Adapted from org/jetbrains/kotlin/ir/util/IrUtils.kt to map IrTypeParameter to IrTypeArgument.
fun IrMemberAccessExpression<*>.getTypeSubstitutionMap(
  irFunction: IrFunction
): Map<IrTypeParameterSymbol, IrTypeArgument> {
  val typeParameters = irFunction.allTypeParameters

  val superQualifierSymbol = (this as? IrCall)?.superQualifierSymbol

  val receiverType =
    superQualifierSymbol?.defaultType ?: getRealDispatcherReceiverForTypeSubstitution(irFunction)

  // Modified: if the receiver if a type parameter, ensure we get the type arguments of all the
  // super types.
  val dispatchReceiverTypeArguments =
    when {
      receiverType == null -> emptyList()
      receiverType.isTypeParameter() ->
        receiverType.superTypes().filterIsInstance<IrSimpleType>().flatMap { it.arguments }
      else -> receiverType.arguments
    }
  // End of modifications

  if (typeParameters.isEmpty() && dispatchReceiverTypeArguments.isEmpty()) {
    return emptyMap()
  }

  var result = mutableMapOf<IrTypeParameterSymbol, IrTypeArgument>()
  if (dispatchReceiverTypeArguments.isNotEmpty()) {
    val parentTypeParameters =
      if (irFunction is IrConstructor) {
        val constructedClass = irFunction.parentAsClass
        if (!constructedClass.isInner && dispatchReceiver != null) {
          throw AssertionError(
            "Non-inner class constructor reference with dispatch receiver:\n${this.dump()}"
          )
        }
        extractTypeParameters(constructedClass.parent as IrClass)
      } else {
        extractTypeParameters(irFunction.parentClassOrNull!!)
      }
    // Modified to map to the actual IrTypeArgument.
    result =
      buildTypeSubstitutionMap(
        parentTypeParameters,
        dispatchReceiverTypeArguments,
        useDeclarationVariance = true,
      )
  }
  // End of modification

  return typeParameters.withIndex().associateTo(result) {
    // Modified to build a IrTypeArgument for member parameters.
    it.value.symbol to makeTypeProjection(typeArguments[it.index]!!, it.value.variance)
    // End of modification
  }
}

/**
 * Collects all type parameters and their substitutions needed for inlining an `irFunction`.
 *
 * Collects all type parameters and their substitutions for a function call, including those from
 * the receiver's type hierarchy.
 */
fun IrFunctionAccessExpression.getCompleteTypeSubstitutionMap(
  irFunction: IrFunction,
  irBuiltins: IrBuiltIns,
): Map<IrTypeParameterSymbol, IrType> {
  val typeSubstitutionMap = mutableMapOf<IrTypeParameterSymbol, IrType>()
  val receiverType =
    (this as? IrCall)?.superQualifierSymbol?.defaultType
      ?: getRealDispatcherReceiverForTypeSubstitution(irFunction)

  if (receiverType != null) {
    for (superType in receiverType.allSuperTypesAndSelf().filterIsInstance<IrSimpleType>()) {
      superType.classOrNull?.owner?.typeParameters?.zip(superType.arguments)?.associateTo(
        typeSubstitutionMap
      ) { (typeParam, typeArg) ->
        val type =
          when (typeArg) {
            is IrStarProjection ->
              if (typeParam.variance == Variance.IN_VARIANCE) {
                irBuiltins.nothingType
              } else {
                typeParam.defaultType
              }
            is IrTypeProjection ->
              // With `in X`, the type argument is only known to be a supertype of `X`. With
              // `out X`, every value is an `X`.
              if (typeArg.variance == Variance.IN_VARIANCE) typeParam.defaultType else typeArg.type
          }
        typeParam.symbol to type
      }
    }
    // The mapping extracted from the supertypes of the receiver can refer to intermediate type
    // parameters that also appear in the mapping. We'll "flatten" the mapping by resolving these
    // intermediate type parameters to their final resolved value.
    typeSubstitutionMap.replaceAll { typeParameter, type ->
      type.resolveWithTypeParameterMapping(typeSubstitutionMap)
    }
  }

  return irFunction.allTypeParameters.withIndex().associateTo(typeSubstitutionMap) {
    it.value.symbol to typeArguments[it.index]!!
  }
}

private fun IrType.resolveWithTypeParameterMapping(
  parameterTypeMapping: Map<IrTypeParameterSymbol, IrType>
): IrType {
  if (isTypeParameter()) {
    val resolvedType = parameterTypeMapping.getOrDefault(classifierOrFail, this)
    if (resolvedType == this) {
      return this
    }
    return resolvedType.resolveWithTypeParameterMapping(parameterTypeMapping)
  } else if (this is IrSimpleType) {
    if (arguments.isEmpty()) {
      return this
    }
    val resolvedArguments = arguments.map {
      it.typeOrNull?.resolveWithTypeParameterMapping(parameterTypeMapping)?.let { type ->
        makeTypeProjection(type, type.variance)
      } ?: it
    }
    return toBuilder().apply { arguments = resolvedArguments }.buildSimpleType()
  }
  return this
}

fun IrType.allSuperTypesAndSelf(): Set<IrType> {
  val allSupertypesIncludingSelf = linkedSetOf<IrType>()
  allSupertypesIncludingSelf.add(this)
  type.superTypes().forEach { allSupertypesIncludingSelf.addAll(it.allSuperTypesAndSelf()) }
  return allSupertypesIncludingSelf
}

// TODO(b/377502016): remove this method when bug on JetBrain side is fixed.
private fun IrMemberAccessExpression<*>.getRealDispatcherReceiverForTypeSubstitution(
  callee: IrFunction
): IrSimpleType? {
  val dispatchReceiver = this.dispatchReceiver
  // With K2, we see extra implicit cast inserted on the dispatch receiver on fakeoverride function
  // calls.
  // The targeted function still being the fakeoverride defined on the original dispatch receiver
  // class (before the implicit cast), we need to return the original type to not lose any type
  // argument information that would break our type substitution mechanism.
  // Ex: let say we have a property `var foo : Foo<String> = ...`, when we call the
  // equals() methods on it, Kotlinc *may* implicitly cast `foo` to `Any` losing the type argument
  // of `Foo`. The call to `equals` is still targeting to the fakeoverride `equals` method defined
  // on Foo.

  // We try to narrow as much as we can the cases where we need to "patch" the dispatchReceiver type
  if (
    dispatchReceiver is IrTypeOperatorCall &&
      dispatchReceiver.operator == IrTypeOperator.IMPLICIT_CAST
  ) {
    val originalDispatchReceiver = dispatchReceiver.argument

    if (
      // We only need that for fake override where we need to propagate type parameter substitution.
      callee.isFakeOverride &&
        // Patch the dispatchReceiver only if the callee is defined on the class of the type before
        // the implicit cast
        callee.parentClassOrNull != null &&
        callee.parentClassOrNull!!.symbol == originalDispatchReceiver.type.classOrNull
    ) {

      return originalDispatchReceiver.type as? IrSimpleType
    }
  }

  return dispatchReceiver?.type as? IrSimpleType
}

// Adapted from org/jetbrains/kotlin/ir/util/IrUtils.kt
val IrFunctionReference.typeSubstitutionMap: Map<IrTypeParameterSymbol, IrTypeArgument>
  get() = getTypeSubstitutionMap(symbol.owner)

val IrFunctionAccessExpression.typeSubstitutionMap: Map<IrTypeParameterSymbol, IrTypeArgument>
  get() = getTypeSubstitutionMap(symbol.owner)

val IrType.typeSubstitutionMap: Map<IrTypeParameterSymbol, IrTypeArgument>
  get() =
    when (this) {
      is IrSimpleType -> this.getTypeSubstitutionMap(useDeclarationVariance = true)
      // TODO(b/226689222): Figure what to do for other subtypes of IrType, e.g. type variable with
      // bounds.
      else -> mapOf()
    }

fun IrSimpleType.getTypeSubstitutionMap(
  useDeclarationVariance: Boolean
): Map<IrTypeParameterSymbol, IrTypeArgument> {
  val typeParameters = classOrNull?.owner?.getAllTypeParameters()?.toList() ?: return mapOf()
  return buildTypeSubstitutionMap(typeParameters, arguments, useDeclarationVariance)
}

private fun buildTypeSubstitutionMap(
  typeParameters: List<IrTypeParameter>,
  typeArguments: List<IrTypeArgument>,
  useDeclarationVariance: Boolean,
): MutableMap<IrTypeParameterSymbol, IrTypeArgument> {
  val result = mutableMapOf<IrTypeParameterSymbol, IrTypeArgument>()
  for ((index, typeParam) in typeParameters.withIndex()) {
    if (index >= typeArguments.size) {
      // When local and anonymous classes that are declared in an inline function, they end up
      // seeing the outer parameters from the inlining context which are unrelated and not
      // referred inside the class; it is ok to not have them in the map.
      break
    }
    var typeArgument = typeArguments[index]
    if (
      useDeclarationVariance &&
        typeArgument is IrStarProjection &&
        typeParam.variance != Variance.IN_VARIANCE
    ) {
      // Star projections don't carry the information of the type bound from the declaration. Here
      // the star projection gets into its equivalent form 'out Bound'. Note that if the declaration
      // have variance 'in' then the star projection can be left alone.
      typeArgument = makeTypeProjection(typeParam.defaultType, Variance.OUT_VARIANCE)
    } else if (
      useDeclarationVariance &&
        typeArgument is IrTypeProjection &&
        typeParam.variance != Variance.INVARIANT &&
        // Only apply the variance from the declaration if it is not explicit in the usage
        typeArgument.variance == Variance.INVARIANT
    ) {
      typeArgument = makeTypeProjection(typeArgument.type, typeParam.variance)
    }
    result[typeParam.symbol] = typeArgument
  }

  return result
}

fun IrType.isArrayType(): Boolean = isArray() || isNullableArray() || isPrimitiveArray()

fun IrType.isClassType(fqName: FqNameUnsafe): Boolean =
  isClassType(fqName, false) || isClassType(fqName, true)

fun IrClassifierSymbol.isKFunctionOrKSuspendFunction() = isKFunction() || isKSuspendFunction()

val IrClass.simpleSourceName: String?
  get() = if (NameUtils.hasName(name)) name.toString() else null

val IrClass.isCapturingEnclosingInstance: Boolean
  get() {
    // Never capture file classes.
    if (parentClassOrNull?.isFileClass == true) return false
    // Classes defined in an object never captures the enclosing object. Any references to the
    // object instance have already been replaced with references to the singleton instance field.
    if (parentClassOrNull?.isObject == true) return false
    // companion declarations annotated with JvmStatic may move in the enclosing class and be part
    // of a static function. Field initializers will be part of the static class initializer
    // function.
    if ((parent as? IrFunction)?.isStatic == true && (parent !is IrConstructor)) return false

    return isInner || (isLocal && parentClassOrNull != null)
  }

val IrClass.isFunctionalInterface: Boolean
  get() = singleAbstractMethod != null

val IrClass.singleAbstractMethod: IrFunction?
  get() {
    if (!isInterface) return null

    // For kotlin code we'll only consider a SAM if it's a fun interface.
    if (!isFromJava() && !isFun) {
      return null
    }

    // For Kotlin this must be a fun interface so we know for certain that there's only a single
    // single abstract method.
    // For Java derived types we're relying upon the fake overrides to resolve all inherited methods
    // for us. That is, if C extends B extends A, then C will contain fake overrides for everything
    // defined on B and A. That allows us to simply check if C contains a SAM.
    return getSingleAbstractMethod()
  }

val IrClass.isAbstract: Boolean
  get() =
    when (modality) {
      Modality.ABSTRACT,
      Modality.SEALED -> true
      else -> false
    }

val IrClass.isFinal: Boolean
  get() = modality == Modality.FINAL

val IrClass.isSealed: Boolean
  get() = modality == Modality.SEALED

val IrClass.isKotlinDataClass: Boolean
  // isClass is needed to exclude types declared as `data object`.
  get() = isData && isClass

fun IrDeclaration.getTopLevelEnclosingClass(): IrClass {
  if (this is IrClass && isTopLevel) {
    return this
  }

  // `parentClassOrNull` should not be null at this point as top level functions/properties have
  // been moved to a class.
  return checkNotNull(parentClassOrNull).getTopLevelEnclosingClass()
}

val IrClassifierSymbol.fqnOrFail: FqName
  get() =
    checkNotNull((owner as? IrDeclarationWithName)?.fqNameWhenAvailable) {
      "Fqn not available for this kind of class [$this]"
    }

val IrType.fqnOrFail: FqName
  get() = checkNotNull(classifierOrNull?.fqnOrFail) { "Fqn not available for this type [$this]" }

val IrFunction.isAbstract: Boolean
  get() = this is IrOverridableMember && modality == Modality.ABSTRACT

val IrFunction.isFinal: Boolean
  get() = this is IrOverridableMember && modality == Modality.FINAL

/**
 * Sequence of annotations on this declaration matching [filter] (tested against qualified
 * annotation names).
 */
fun IrDeclaration.getAllAnnotations(filter: Predicate<String>): Sequence<IrAnnotation> = sequence {
  yieldAll(javaLikeAnnotations(filter))

  val correspondingProperty =
    when {
      // Look on the property if this is a property getter or setter.
      this@getAllAnnotations is IrSimpleFunction -> correspondingPropertySymbol?.owner
      // Annotations targeting the field are already directly present on the `IrField`. We only
      // propagate property-level annotations from `IrProperty` when there are no accessors (e.g.
      // `@JvmField`), to avoid duplicating property annotations on both accessors and backing
      // fields in the J2CL AST which can cause issues (e.g. ambiguity for jsinterop).
      this@getAllAnnotations is IrField &&
        correspondingPropertySymbol?.owner?.hasAccessors == false ->
        correspondingPropertySymbol?.owner
      else -> null
    }
  if (correspondingProperty != null) {
    yieldAll(correspondingProperty.javaLikeAnnotations(filter))
  }
}

/**
 * Annotations directly on this declaration matching [filter] for Java/J2CL AST representation.
 *
 * Excludes annotations on companion object forwarding methods for `@JvmStatic` members (and their
 * parameters), since those annotations are moved to the static declarations on the enclosing class.
 */
private fun IrDeclaration.javaLikeAnnotations(filter: Predicate<String>): List<IrAnnotation> =
  if (isJvmStaticInCompanion) emptyList()
  else
    annotations.filter { annotation ->
      val classId = annotation.classSymbol.owner.classId
      classId != null && filter.test(classId.asSingleFqName().asString())
    }

private val IrDeclaration.isJvmStaticInCompanion: Boolean
  get() {
    val declarationContext = if (this is IrValueParameter) parent as IrDeclaration else this
    return declarationContext.isCompanionMember &&
      declarationContext.hasAnnotation(JVM_STATIC_FQ_NAME)
  }

val IrDeclaration.isSynthetic
  get() =
    origin.isSynthetic ||
      isCompanionInstanceField ||
      isNonJvmFieldCompanionPropertyBackingField ||
      isDataClassSyntheticHelper

private val IrDeclaration.isCompanionInstanceField: Boolean
  get() =
    origin == IrDeclarationOrigin.FIELD_FOR_OBJECT_INSTANCE &&
      this is IrField &&
      type.getClass()?.isCompanion == true

private val IrDeclaration.isNonJvmFieldCompanionPropertyBackingField: Boolean
  get() =
    origin == JvmLoweredDeclarationOrigin.COMPANION_PROPERTY_BACKING_FIELD &&
      this is IrField &&
      !isJvmField

private val IrDeclaration.isDataClassSyntheticHelper: Boolean
  get() =
    this is IrFunction &&
      origin == IrDeclarationOrigin.GENERATED_DATA_CLASS_MEMBER &&
      (name == DATA_CLASS_COPY || name.asString().startsWith(DATA_CLASS_COMPONENT_PREFIX))

/**
 * Returns `true` for stub artifacts of the Kotlin frontend that shouldn't reach to J2CL AST or type
 * model.
 */
val IrDeclaration.isKotlinStub
  get() =
    isFakeOverride ||
      // Lowered properties/typealiases with annotations get a synthetic stub function added to hold
      // onto the original annotations. We have no use for these stubs.
      origin == JvmLoweredDeclarationOrigin.SYNTHETIC_METHOD_FOR_PROPERTY_OR_TYPEALIAS_ANNOTATIONS

val IrDeclaration.isImplicitConstructor: Boolean
  get() =
    this is IrConstructor &&
      isPrimary &&
      startOffset == parentAsClass.startOffset &&
      endOffset == parentAsClass.endOffset

private val clinitName = Name.special("<clinit>")

val IrDeclaration.isClinit: Boolean
  get() = this is IrFunction && name == clinitName

private val IrFunction.isPropertyGetter: Boolean
  get() = this is IrSimpleFunction && this == this.correspondingPropertySymbol?.owner?.getter

val IrFunction.hasVoidReturn: Boolean
  get() = returnType.isUnit() && !isPropertyGetter

val IrFunction.isLambda: Boolean
  get() = origin == IrDeclarationOrigin.LOCAL_FUNCTION_FOR_LAMBDA

fun IrFunction.resolveName(jvmBackendContext: JvmBackendContext): String? =
  when (this) {
    is IrConstructor -> null
    is IrSimpleFunction -> this.resolveName(jvmBackendContext) + getLocalSuffix()
  }

private fun IrFunction.getLocalSuffix(): String {
  // Whether the IrFunction is a local function itself.
  val isLocal = visibility.delegate == Visibilities.Local
  if (!isLocal) {
    return ""
  }
  var index = 0
  val function = this
  var found = false
  parent.acceptChildrenVoid(
    object : IrVisitorVoid() {
      override fun visitElement(element: IrElement) {
        if (!found && element !is IrDeclarationParent) {
          element.acceptChildrenVoid(this)
        }
      }

      override fun visitFunction(declaration: IrFunction) {
        if (declaration.symbol == function.symbol) {
          found = true
        }
        if (!found && declaration.name == function.name) {
          // There is a another local function with the same name that appears before the
          // local function we are looking for. Keep track of the count to add as a suffix.
          index++
        }
      }
    }
  )
  if (index == 0) {
    return ""
  }
  return "_$$index"
}

private fun IrSimpleFunction.resolveName(jvmBackendContext: JvmBackendContext): String {
  // Pretend the function is public when mapping the signature. We want to avoid internal name
  // mangling for now.
  // TODO(b/236236685): Revisit this if we decide to mangle internal names.
  val jvmName = runAsIfNonInternalFunction {
    // We don't use resolveFunctionName directly here as that doesn't first resolve special
    // builtins to their original JVM function. Instead we'll map the entire signature and then take
    // the name.
    Name.guessByFirstCharacter(
      jvmBackendContext.defaultMethodSignatureMapper.mapAsmMethod(this).name
    )
  }

  val resolvedName =
    if (jvmName != name) {
      jvmName
    } else if (signatureRequiresMangling) {
      // TODO(b/317553886): Signature mangling should be applied during inline class lowering.
      InlineClassAbi.mangledNameFor(this, mangleReturnTypes = true, useOldMangleRules = false)
    } else {
      name
    }
  return resolvedName.sanitizeName()
}

private fun <R> IrSimpleFunction.runAsIfNonInternalFunction(block: IrSimpleFunction.() -> R): R {
  val originalVisibility = visibility
  if (visibility == DescriptorVisibilities.INTERNAL) {
    visibility = DescriptorVisibilities.PUBLIC
  }
  try {
    return block()
  } finally {
    visibility = originalVisibility
  }
}

val IrDeclarationWithName.sanitizedName: String
  get() {
    if (this is IrFunction) {
      throw IllegalStateException("Use IrFunction.resolveName(jvmBackendContext) instead")
    }
    return name.sanitizeName()
  }

fun Name.sanitizeName() = JsUtils.sanitizeJsIdentifier(this.asStringStripSpecialMarkers())

val IrSimpleFunction.signatureRequiresMangling
  get() =
    (nonDispatchParameters.any { it.type.getRequiresMangling() } ||
      returnType.getRequiresMangling()) &&
      // TODO(b/317553886): Bridge methods should be created for overrides as part of lowering.
      !isOverridableOrOverrides

fun IrBreakContinue.resolveLabel(): String? = label ?: loop.label

internal val IrDeclaration.isCompanionMember: Boolean
  get() = (parent as? IrClass)?.isCompanion == true

val IrElement.isTemporaryVariable: Boolean
  get() = this is IrVariable && origin == IrDeclarationOrigin.IR_TEMPORARY_VARIABLE

val IrProperty.hasAccessors: Boolean
  get() = !backingField.isJvmField && (getter.isDefinedAccessor || setter.isDefinedAccessor)

// Private properties with no explicit accessors do not have accessors.
private val IrFunction?.isDefinedAccessor
  get() = this != null && !isPrivateDefaultPropertyAccessor

private val IrFunction.isPrivateDefaultPropertyAccessor
  get() =
    visibility == DescriptorVisibilities.PRIVATE &&
      origin == IrDeclarationOrigin.DEFAULT_PROPERTY_ACCESSOR &&
      (this is IrSimpleFunction && correspondingPropertySymbol != null)

/**
 * Computes the signatures of any bridge methods that are overridden by this function.
 *
 * Only overrides coming from Kotlin will be considered as only Kotlin supertypes will be injecting
 * the bridges. While Java can override the specialized methods, that will only occur if it extends
 * from a Kotlin class that already added the bridge.
 *
 * See: org.jetbrains.kotlin.backend.jvm.lower.BridgeLowering.kt
 */
fun overriddenSpecialBridgeSignatures(
  context: JvmBackendContext,
  function: IrSimpleFunction,
): List<Method> =
  function.allOverridden().flatMapTo(arrayListOf()) { computeSpecialBridgeSignatures(context, it) }

private fun computeSpecialBridgeSignatures(
  context: JvmBackendContext,
  function: IrSimpleFunction,
): List<Method> {
  if (function.parentAsClass.isInterface || function.isFromJava()) return emptyList()
  val signature = context.bridgeLoweringCache.computeJvmMethod(function)
  val specialBridge =
    context.bridgeLoweringCache.computeSpecialBridge(function) ?: return emptyList()
  return buildList {
    if (specialBridge.signature != signature) {
      add(specialBridge.signature)
    }
    val unsubstitutedSpecialBridge = specialBridge.unsubstitutedSpecialBridge
    if (unsubstitutedSpecialBridge != null && unsubstitutedSpecialBridge.signature != signature) {
      add(unsubstitutedSpecialBridge.signature)
    }
  }
}

/**
 * Returns whether this function, a Kotlin declaration, directly implements the JRE method behind
 * [specialBridge], in which case it is modeled with the JRE parameter types.
 *
 * For example, `getOrDefault(key: K, defaultValue: V)` in a class or interface generic on `K` has
 * the same JVM signature as `Map.getOrDefault(Object, V)`, so no separate special bridge is
 * generated for it. Modeled with its Kotlin parameter types, its key would become a `String` in a
 * subtype that specializes `K` to `String`, and so would the key of the bridge for the JS method
 * `getOrDefault`, which must accept any object.
 */
fun IrSimpleFunction.isKotlinImplementationOfJreMethod(
  context: JvmBackendContext,
  specialBridge: SpecialBridge,
): Boolean {
  // Only declarations, not fake overrides.
  if (isFakeOverride) return false

  // Only the special methods that check their arguments at runtime and whose JRE signature has
  // type parameters, i.e. `Map.get`, `Map.getOrDefault` and `MutableMap.remove(key)`.
  if (specialBridge.methodInfo == null || specialBridge.substitutedParameterTypes == null) {
    return false
  }

  // When the JVM signatures differ, e.g. for `getOrDefault(key: String, defaultValue: V)`, a
  // separate special bridge with the JRE parameter types is generated, and the declaration keeps
  // its Kotlin parameter types.
  return specialBridge.signature == context.bridgeLoweringCache.computeJvmMethod(this)
}
