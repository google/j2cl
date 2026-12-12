/*
 * Copyright 2021 Google Inc.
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
package com.google.j2cl.transpiler.backend.kotlin

import com.google.j2cl.transpiler.ast.AstUtils.getConstructorInvocation
import com.google.j2cl.transpiler.ast.AstUtils.getGeneratedBy
import com.google.j2cl.transpiler.ast.AstUtils.isAnnotatedWithAutoBuilder
import com.google.j2cl.transpiler.ast.AstUtils.isAnnotatedWithAutoValue
import com.google.j2cl.transpiler.ast.AstUtils.isAnnotatedWithAutoValueBuilder
import com.google.j2cl.transpiler.ast.AstUtils.isAutoBuilderGenerated
import com.google.j2cl.transpiler.ast.AstUtils.isAutoValueGenerated
import com.google.j2cl.transpiler.ast.Method
import com.google.j2cl.transpiler.ast.Type
import com.google.j2cl.transpiler.ast.TypeDeclaration
import com.google.j2cl.transpiler.ast.TypeDescriptor
import com.google.j2cl.transpiler.ast.TypeDescriptors.isJavaLangAnnotationAnnotation
import com.google.j2cl.transpiler.ast.TypeDescriptors.isJavaLangEnum
import com.google.j2cl.transpiler.ast.TypeDescriptors.isJavaLangObject
import com.google.j2cl.transpiler.ast.TypeDescriptors.isJavaLangRecord
import com.google.j2cl.transpiler.backend.kotlin.KotlinSource.INTERFACE_KEYWORD
import com.google.j2cl.transpiler.backend.kotlin.KotlinSource.annotation
import com.google.j2cl.transpiler.backend.kotlin.KotlinSource.assignment
import com.google.j2cl.transpiler.backend.kotlin.KotlinSource.literal
import com.google.j2cl.transpiler.backend.kotlin.objc.comment
import com.google.j2cl.transpiler.backend.kotlin.source.Source
import com.google.j2cl.transpiler.backend.kotlin.source.Source.Companion.afterSpace
import com.google.j2cl.transpiler.backend.kotlin.source.Source.Companion.block
import com.google.j2cl.transpiler.backend.kotlin.source.Source.Companion.colonSeparated
import com.google.j2cl.transpiler.backend.kotlin.source.Source.Companion.commaSeparated
import com.google.j2cl.transpiler.backend.kotlin.source.Source.Companion.emptyLineSeparated
import com.google.j2cl.transpiler.backend.kotlin.source.Source.Companion.inNewLine
import com.google.j2cl.transpiler.backend.kotlin.source.Source.Companion.inNewLinesPlusCommas
import com.google.j2cl.transpiler.backend.kotlin.source.Source.Companion.inNewLinesWithCommas
import com.google.j2cl.transpiler.backend.kotlin.source.Source.Companion.inOptionalParentheses
import com.google.j2cl.transpiler.backend.kotlin.source.Source.Companion.inParentheses
import com.google.j2cl.transpiler.backend.kotlin.source.Source.Companion.inSquareBrackets
import com.google.j2cl.transpiler.backend.kotlin.source.Source.Companion.indentedMultiLine
import com.google.j2cl.transpiler.backend.kotlin.source.Source.Companion.join
import com.google.j2cl.transpiler.backend.kotlin.source.Source.Companion.newLineSeparated
import com.google.j2cl.transpiler.backend.kotlin.source.Source.Companion.source
import com.google.j2cl.transpiler.backend.kotlin.source.Source.Companion.spaceSeparated
import com.google.j2cl.transpiler.backend.kotlin.source.orEmpty

/**
 * Provides context for translating Java types to Kotlin types.
 *
 * @property nameSources underlying name sources
 */
internal data class TypeSources(val nameSources: NameSources) {
  private val environment: Environment
    get() = nameSources.environment

  private fun memberSources(type: Type): MemberSources =
    MemberSources(nameSources.plusLocalNames(type), type)

  private fun expressionSources(type: Type): ExpressionSources =
    ExpressionSources(nameSources.plusLocalNames(type), type)

  private val annotationSources: AnnotationSources
    get() = AnnotationSources(nameSources)

  private val jsInteropAnnotationSources: JsInteropAnnotationSources
    get() = JsInteropAnnotationSources(nameSources)

  private val objCNameSources: ObjCNameSources
    get() = ObjCNameSources(nameSources)

  /** Returns source for the given type. */
  fun typeSource(type: Type): Source =
    type.declaration.let { typeDeclaration ->
      if (typeDeclaration.isKtNative) {
        nativeTypeSource(type)
      } else {
        newLineSeparated(
            objCNameSources.objectiveCAnnotationSource(typeDeclaration),
            objCNameSources.swiftNameAnnotationSource(typeDeclaration),
            objCNameSources.hiddenFromObjCAnnotationSource(typeDeclaration),
            jsInteropAnnotationSources.jsInteropAnnotationsSource(typeDeclaration),
            autoValueOrBuilderAnnotationsSource(typeDeclaration),
            jvmRecordAnnotationSource(typeDeclaration),
            suppressAnnotationSource(type),
            spaceSeparated(
              visibilityModifierSource(typeDeclaration),
              inheritanceModifierSource(typeDeclaration),
              classModifiersSource(typeDeclaration),
              kindModifiersSource(typeDeclaration),
              colonSeparated(
                join(typeDeclarationSource(type), ktPrimaryConstructorSource(type)),
                superTypesSource(type),
              ),
              nameSources.whereClauseSource(
                typeDeclaration.directlyDeclaredTypeParameterDescriptors
              ),
              typeBodySource(type, skipEmptyBlock = true),
            ),
          )
          // TODO(b/552479623): Remove umbrella mapping and use specific mappings instead.
          .withMapping(type.sourcePosition)
      }
    }

  /** Returns source with body of the given type. */
  fun typeBodySource(type: Type, skipEmptyBlock: Boolean = false): Source =
    memberSources(type).run {
      block(
        emptyLineSeparated(
          Source.emptyUnless(type.isEnum) { memberSources(type).enumValuesSource(type) },
          emptyLineSeparated(type.ktMembers.map { memberSources(type).source(it) }),
        ),
        skipEmptyBlock = skipEmptyBlock,
      )
    }

  private fun ktPrimaryConstructorSource(type: Type): Source {
    val ktPrimaryConstructor = type.ktPrimaryConstructor
    return when {
      type.declaration.isAnnotation ->
        // Translate non-static annotation methods as constructor parameters.
        memberSources(type).run {
          inOptionalParentheses(
            indentedMultiLine(
              inNewLinesWithCommas(type.methods.filter { !it.isStatic }.map { memberSource(it) })
            )
          )
        }
      type.declaration.isJavaRecord ->
        inParentheses(
          memberSources(type).let { memberSources ->
            indentedMultiLine(
              inNewLinesPlusCommas(type.javaRecordKtMembers.map { memberSources.source(it) })
            )
          }
        )
      ktPrimaryConstructor != null ->
        memberSources(type).let { memberSources ->
          join(
            annotationsAndModifiersSource(
              memberSources.annotationsSource(ktPrimaryConstructor),
              KotlinSource.CONSTRUCTOR_KEYWORD.withMapping(ktPrimaryConstructor.sourcePosition),
            ),
            memberSources.methodParametersSource(ktPrimaryConstructor),
          )
        }
      environment.needExplicitPrimaryConstructor(type) ->
        // Implicit constructors needs to follow the visiblity transpilation rules for members that
        // are different than the visibility transpilation rules for the class.
        join(
          Source.SPACE,
          spaceSeparated(
            environment
              .ktVisibility(type.typeDescriptor.defaultConstructorMethodDescriptor!!)
              .source,
            KotlinSource.CONSTRUCTOR_KEYWORD.withMapping(type.sourcePosition),
          ),
          inParentheses(Source.EMPTY),
        )
      else -> Source.EMPTY
    }
  }

  private fun annotationsAndModifiersSource(annotations: Source, modifiers: Source): Source =
    if (annotations.isEmpty()) {
      afterSpace(modifiers)
    } else {
      inNewLine(newLineSeparated(annotations, modifiers))
    }

  private fun typeDeclarationSource(type: Type): Source =
    join(
      typeIdentifierSource(type),
      nameSources.typeParametersSource(type.declaration.directlyDeclaredTypeParameterDescriptors),
    )

  private fun superTypesSource(type: Type): Source =
    type.declaredSuperTypeDescriptors
      .asSequence()
      .filter { !isJavaLangObject(it) }
      .filter { !isJavaLangEnum(it) }
      .filter { !isJavaLangRecord(it) }
      .filter { !isJavaLangAnnotationAnnotation(it) || !type.declaration.isAnnotation }
      .map { superTypeSource(type, it) }
      .toList()
      .let { commaSeparated(it) }

  private fun superTypeSource(type: Type, superTypeDescriptor: TypeDescriptor): Source =
    join(
      nameSources.typeDescriptorSource(superTypeDescriptor.toNonNullable(), asSuperType = true),
      superTypeInvocationSource(type, superTypeDescriptor),
    )

  private fun superTypeInvocationSource(type: Type, superTypeDescriptor: TypeDescriptor): Source =
    Source.emptyUnless(superTypeDescriptor.isClass) {
      if (!type.hasConstructors()) {
        inParentheses(Source.EMPTY)
      } else {
        type.ktPrimaryConstructor?.let { constructorInvocationSource(type, it) }.orEmpty()
      }
    }

  private fun constructorInvocationSource(type: Type, method: Method): Source =
    getConstructorInvocation(method)?.let { expressionSources(type).invocationSource(it) }
      ?: inParentheses(Source.EMPTY)

  private fun autoValueOrBuilderAnnotationsSource(typeDeclaration: TypeDeclaration): Source =
    when {
      isAnnotatedWithAutoValue(typeDeclaration) ->
        annotation(
          nameSources.topLevelQualifiedNameSource("javaemul.lang.annotations.WasAutoValue")
        )
      isAnnotatedWithAutoValueBuilder(typeDeclaration) ->
        annotation(
          nameSources.topLevelQualifiedNameSource("javaemul.lang.annotations.WasAutoValue.Builder")
        )
      isAnnotatedWithAutoBuilder(typeDeclaration) ->
        annotation(
          nameSources.topLevelQualifiedNameSource("javaemul.lang.annotations.WasAutoBuilder")
        )
      isAutoValueGenerated(typeDeclaration) || isAutoBuilderGenerated(typeDeclaration) ->
        annotation(
          nameSources.topLevelQualifiedNameSource("javax.annotation.processing.Generated"),
          assignment(
            source("value"),
            inSquareBrackets(commaSeparated(getGeneratedBy(typeDeclaration).map { literal(it) })),
          ),
        )
      else -> Source.EMPTY
    }

  private fun suppressAnnotationSource(type: Type): Source =
    annotationSources.suppressAnnotationSource(
      type.declaration,
      additionalSuppressions =
        buildList {
          if (type.needsIncompatibleObjCNameOverrideSuppression) {
            add("INCOMPATIBLE_OBJC_NAME_OVERRIDE")
          }
        },
    )

  private fun jvmRecordAnnotationSource(typeDeclaration: TypeDeclaration): Source =
    Source.emptyUnless(typeDeclaration.isJvmRecord) {
      annotation(nameSources.topLevelQualifiedNameSource("kotlin.jvm.JvmRecord"))
    }

  /**
   * Returns source with:
   * ```
   * interface TypeCompanionSupplier {
   *   val companion: Type.Companion
   * }
   * ```
   */
  internal fun companionSupplierInterfaceSource(type: Type): Source =
    Source.emptyUnless(type.needsCompanionSupplierInterface) {
      spaceSeparated(
        INTERFACE_KEYWORD,
        source(type.declaration.ktSimpleName + "CompanionSupplier")
          .withMapping(type.sourcePosition),
        block(memberSources(type).companionSupplierInterfaceMethodSource(type)),
      )
    }

  private companion object {
    fun classModifiersSource(typeDeclaration: TypeDeclaration): Source =
      Source.emptyUnless(typeDeclaration.isKtInner) { KotlinSource.INNER_KEYWORD }

    fun nativeTypeSource(type: Type): Source =
      comment(
        spaceSeparated(
          KotlinSource.NATIVE_KEYWORD,
          KotlinSource.CLASS_KEYWORD,
          typeIdentifierSource(type),
        )
      )

    fun typeIdentifierSource(type: Type): Source =
      identifierSource(type.declaration.ktSimpleName).withMapping(type.sourcePosition)

    fun visibilityModifierSource(typeDeclaration: TypeDeclaration): Source =
      typeDeclaration.declaredKtVisibility?.source.orEmpty()

    fun inheritanceModifierSource(typeDeclaration: TypeDeclaration): Source =
      Source.emptyUnless(typeDeclaration.isClass && !typeDeclaration.isFinal) {
        when {
          typeDeclaration.isAbstract -> KotlinSource.ABSTRACT_KEYWORD
          typeDeclaration.isOpen -> KotlinSource.OPEN_KEYWORD
          else -> Source.EMPTY
        }
      }

    fun kindModifiersSource(typeDeclaration: TypeDeclaration): Source =
      when (typeDeclaration.kind!!) {
        TypeDeclaration.Kind.CLASS ->
          spaceSeparated(dataModifierSource(typeDeclaration), KotlinSource.CLASS_KEYWORD)
        TypeDeclaration.Kind.INTERFACE ->
          if (typeDeclaration.isAnnotation) {
            spaceSeparated(KotlinSource.ANNOTATION_KEYWORD, KotlinSource.CLASS_KEYWORD)
          } else {
            spaceSeparated(funModifierSource(typeDeclaration), KotlinSource.INTERFACE_KEYWORD)
          }
        TypeDeclaration.Kind.ENUM ->
          spaceSeparated(KotlinSource.ENUM_KEYWORD, KotlinSource.CLASS_KEYWORD)
      }

    fun funModifierSource(typeDeclaration: TypeDeclaration): Source =
      Source.emptyUnless(typeDeclaration.isKtFunctionalInterface) { KotlinSource.FUN_KEYWORD }

    fun dataModifierSource(typeDeclaration: TypeDeclaration): Source =
      Source.emptyUnless(typeDeclaration.isJavaRecord) { KotlinSource.DATA_KEYWORD }
  }
}
