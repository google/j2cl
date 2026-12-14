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
package com.google.j2cl.transpiler.passes;

import static com.google.common.base.Preconditions.checkState;

import com.google.j2cl.common.SourcePosition;
import com.google.j2cl.transpiler.ast.AbstractRewriter;
import com.google.j2cl.transpiler.ast.ArrayTypeDescriptor;
import com.google.j2cl.transpiler.ast.DeclaredTypeDescriptor;
import com.google.j2cl.transpiler.ast.Expression;
import com.google.j2cl.transpiler.ast.Method;
import com.google.j2cl.transpiler.ast.MethodCall;
import com.google.j2cl.transpiler.ast.MethodDescriptor;
import com.google.j2cl.transpiler.ast.MethodDescriptor.MethodOrigin;
import com.google.j2cl.transpiler.ast.NumberLiteral;
import com.google.j2cl.transpiler.ast.PrimitiveTypeDescriptor;
import com.google.j2cl.transpiler.ast.PrimitiveTypes;
import com.google.j2cl.transpiler.ast.ReturnStatement;
import com.google.j2cl.transpiler.ast.StringLiteral;
import com.google.j2cl.transpiler.ast.Type;
import com.google.j2cl.transpiler.ast.TypeDeclaration;
import com.google.j2cl.transpiler.ast.TypeDeclaration.Origin;
import com.google.j2cl.transpiler.ast.TypeDescriptor;
import com.google.j2cl.transpiler.ast.TypeDescriptors;
import com.google.j2cl.transpiler.ast.TypeLiteral;

/** Adds support for type literals and getClass(). */
public class ImplementClassMetadataViaGetters extends NormalizationPass {

  @Override
  public void applyTo(Type type) {
    synthesizeLazyGetClassGetter(type);
    synthesizeGetClassImplementationMethods(type);
    replaceTypeLiterals(type);
  }

  private void synthesizeLazyGetClassGetter(Type type) {
    // Only synthesize the getter in the type where the metadata for the underlying type is stored,
    // e.g. overlays of JsFunction interfaces do not hold the metadata.
    if (!type.getUnderlyingTypeDeclaration()
        .getMetadataTypeDeclaration()
        .equals(type.getDeclaration())) {
      return;
    }
    createClassLiteralMethod(type);
  }

  private static final String GET_CLASS_IMPL_METHOD_NAME = "$getClassImpl";

  /** Synthesizes the getClass() override for this class. */
  private static void synthesizeGetClassImplementationMethods(Type type) {
    if (!needsGetClassImplementation(type)) {
      return;
    }

    if (TypeDescriptors.isJavaLangObject(type.getTypeDescriptor())) {
      // Remove $getClassImpl from object since it will be synthesized to return
      // Object.class.
      type.getMembers()
          .removeIf(m -> m.getDescriptor().getName().equals(GET_CLASS_IMPL_METHOD_NAME));
    }

    // return Type.class;
    type.addMember(
        Method.builder()
            .setMethodDescriptor(type.getTypeDescriptor().getGetClassImplMethodDescriptor())
            .addStatements(
                ReturnStatement.builder()
                    .setExpression(
                        getTypeLiteral(type.getSourcePosition(), type.getTypeDescriptor()))
                    .setSourcePosition(SourcePosition.NONE)
                    .build())
            .setSourcePosition(SourcePosition.NONE)
            .build());
  }

  private static boolean needsGetClassImplementation(Type type) {
    if (type.isInterface() || type.isNative() || type.isOverlayImplementation()) {
      return false;
    }
    return type.getDeclaration().getOrigin() != Origin.LAMBDA_IMPLEMENTOR;
  }

  private static Expression getTypeLiteral(
      SourcePosition sourcePosition, DeclaredTypeDescriptor typeDescriptor) {
    if (TypeDescriptors.isWasmArraySubtype(typeDescriptor)) {
      // This is a WasmArray implementation class, hence we need to return the type literal for
      // the corresponding array type.
      // TODO(b/184675805): Remove or refactor workaround when full support for array class
      // metadata is implemented.
      return new TypeLiteral(
          sourcePosition, typeDescriptor.getFieldDescriptor("elements").getTypeDescriptor());
    }

    return new TypeLiteral(sourcePosition, typeDescriptor);
  }

  /** Replaces type literals in the AST for the corresponding call to the synthetic lazy getter. */
  private void replaceTypeLiterals(Type type) {
    type.accept(
        new AbstractRewriter() {
          @Override
          public Expression rewriteTypeLiteral(TypeLiteral typeLiteral) {
            return implementTypeLiteral(typeLiteral.getReferencedTypeDescriptor());
          }
        });
  }

  /** Returns a call to obtain the class literal using the corresponding lazy getter. */
  private Expression implementTypeLiteral(TypeDescriptor typeDescriptor) {
    if (typeDescriptor.isNative()) {
      // TODO(b/283369109): Decide the semantics of type literal for native types, for now
      // return a null.
      getProblems()
          .warning(
              "Native type '%s' class literals are not supported (b/283369109).",
              typeDescriptor.getReadableDescription());
      return TypeDescriptors.get().javaLangClass.getNullValue();
    }
    if (typeDescriptor.isArray()) {
      ArrayTypeDescriptor arrayTypeDescriptor = (ArrayTypeDescriptor) typeDescriptor;
      return MethodCall.builderFrom(
              TypeDescriptors.get()
                  .javaLangClass
                  .getMethodDescriptor("getArrayType", PrimitiveTypes.INT))
          .setQualifier(implementTypeLiteral(arrayTypeDescriptor.getLeafTypeDescriptor()))
          .setArguments(NumberLiteral.fromInt(arrayTypeDescriptor.getDimensions()))
          .build();
    }
    return getClassLiteralMethodCall(typeDescriptor.toRawTypeDescriptor());
  }

  private Expression getClassLiteralMethodCall(TypeDescriptor typeDescriptor) {
    return MethodCall.builderFrom(getLazyClassMetadataGetterMethodDescriptor(typeDescriptor))
        .build();
  }

  /**
   * Creates the lazy getter for the class literal of the type described by {@code type}.
   *
   * <p>Note that {@code type} is where the metadata is stored, which might be different from the
   * type the metadata describes, e.g. overlays store the metadata for the types they overlay.
   */
  private void createClassLiteralMethod(Type type) {
    DeclaredTypeDescriptor describedTypeDescriptor =
        type.getUnderlyingTypeDeclaration().toDescriptor();

    type.synthesizeLazilyInitializedField(
        "$class",
        getClassObjectCreationExpression(describedTypeDescriptor),
        getLazyClassMetadataGetterMethodDescriptor(describedTypeDescriptor));

    // If it is a boxed type generate also the getter for the corresponding primitive type literal.
    if (TypeDescriptors.isBoxedType(describedTypeDescriptor)
        || TypeDescriptors.isJavaLangVoid(describedTypeDescriptor)) {
      PrimitiveTypeDescriptor primitiveTypeDescriptor = describedTypeDescriptor.toUnboxedType();
      type.synthesizeLazilyInitializedField(
          "$primitiveClass",
          getClassObjectCreationExpression(primitiveTypeDescriptor),
          getLazyClassMetadataGetterMethodDescriptor(primitiveTypeDescriptor));
    }
  }

  /** Creates expression that instantiates the class object for {@code typeDescriptor}. */
  private Expression getClassObjectCreationExpression(TypeDescriptor typeDescriptor) {
    if (typeDescriptor.isPrimitive()) {
      PrimitiveTypeDescriptor primitiveTypeDescriptor = (PrimitiveTypeDescriptor) typeDescriptor;
      return getClassObjectCreationExpression(
          "createForPrimitive",
          new StringLiteral(primitiveTypeDescriptor.getSimpleSourceName()),
          new StringLiteral(primitiveTypeDescriptor.getSignature()));
    }

    DeclaredTypeDescriptor declaredTypeDescriptor = (DeclaredTypeDescriptor) typeDescriptor;
    StringLiteral name = new StringLiteral(getClassName(declaredTypeDescriptor));
    if (declaredTypeDescriptor.isClass()) {
      DeclaredTypeDescriptor superTypeDescriptor = declaredTypeDescriptor.getSuperTypeDescriptor();
      // Class literals for native types are not supported (b/283369109), so the superclass of a
      // native type, as well as native superclasses, are not recorded.
      Expression superClassExpression =
          declaredTypeDescriptor.isNative()
                  || superTypeDescriptor == null
                  || superTypeDescriptor.isNative()
              ? TypeDescriptors.get().javaLangClass.getDefaultValue()
              : getClassLiteralMethodCall(superTypeDescriptor.toRawTypeDescriptor());
      return getClassObjectCreationExpression("createForClass", name, superClassExpression);
    } else if (declaredTypeDescriptor.isInterface()) {
      return getClassObjectCreationExpression("createForInterface", name);
    } else if (declaredTypeDescriptor.isEnum()) {
      return getClassObjectCreationExpression("createForEnum", name);
    } else {
      throw new IllegalStateException("Unexpected type: " + typeDescriptor);
    }
  }

  private static String getClassName(DeclaredTypeDescriptor typeDescriptor) {
    TypeDeclaration typeDeclaration = typeDescriptor.getTypeDeclaration();
    // For native types the qualified JavaScript name is more useful to identify the type, in
    // particular for debugging. This is consistent with the Closure backend.
    return typeDeclaration.isNative()
        ? typeDeclaration.getQualifiedJsName()
        : typeDeclaration.getQualifiedBinaryName();
  }

  /** Creates expression that instantiates the class object for {@code typeDescriptor}. */
  private Expression getClassObjectCreationExpression(
      String creationMethodName, Expression... arguments) {
    return MethodCall.builderFrom(
            TypeDescriptors.get().javaLangClass.getMethodDescriptorByName(creationMethodName))
        .setArguments(arguments)
        .build();
  }

  /** Returns the descriptor for the getter of {@code typeDescriptor}. */
  private static MethodDescriptor getLazyClassMetadataGetterMethodDescriptor(
      TypeDescriptor typeDescriptor) {
    if (typeDescriptor instanceof DeclaredTypeDescriptor declaredTypeDescriptor) {
      return getLazyClassMetadataGetterMethodDescriptor(
          declaredTypeDescriptor, "$getClassMetadata");
    }
    checkState(typeDescriptor instanceof PrimitiveTypeDescriptor);
    return getLazyClassMetadataGetterMethodDescriptor(
        typeDescriptor.toBoxedType(), "$getClassMetadataForPrimitive");
  }

  /**
   * Returns the descriptor for the getter of the class metadata of {@code typeDescriptor}.
   *
   * <p>The getter is a member of the type where the metadata is stored, which might be different
   * from the type the metadata describes (see {@link TypeDescriptor#getMetadataTypeDeclaration}).
   */
  private static MethodDescriptor getLazyClassMetadataGetterMethodDescriptor(
      DeclaredTypeDescriptor typeDescriptor, String name) {
    return MethodDescriptor.builder()
        .setName(name)
        .setReturnTypeDescriptor(TypeDescriptors.get().javaLangClass)
        .setEnclosingTypeDescriptor(
            typeDescriptor.getMetadataTypeDeclaration().toRawTypeDescriptor())
        .setOrigin(MethodOrigin.SYNTHETIC_CLASS_LITERAL_GETTER)
        .setStatic(true)
        .build();
  }
}
