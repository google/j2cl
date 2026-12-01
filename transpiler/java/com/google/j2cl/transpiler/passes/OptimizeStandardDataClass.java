/*
 * Copyright 2026 Google Inc.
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

import static com.google.common.collect.ImmutableSet.toImmutableSet;

import com.google.common.collect.ImmutableSet;
import com.google.j2cl.transpiler.ast.DeclaredTypeDescriptor;
import com.google.j2cl.transpiler.ast.FieldDescriptor;
import com.google.j2cl.transpiler.ast.Library;
import com.google.j2cl.transpiler.ast.MethodDescriptor;
import com.google.j2cl.transpiler.ast.Type;
import com.google.j2cl.transpiler.ast.TypeDeclaration;
import com.google.j2cl.transpiler.ast.TypeDescriptors;
import com.google.j2cl.transpiler.ast.Variable;
import java.util.ArrayList;
import java.util.List;

/**
 * Optimize standard (Non-@JvmRecord) Kotlin data classes using {@code ValueType} to reduce their
 * code size.
 */
public class OptimizeStandardDataClass extends LibraryNormalizationPass {

  @Override
  public void applyTo(Library library) {
    library
        .streamTypes()
        .filter(t -> isOptimizableStandardDataClass(t.getDeclaration()))
        .forEach(type ->
            ValueTypeOptimizer.optimizeAsValueType(
                type, getObjectMethodsMask(type), getExcludedFields(type)));
  }

  private static int getObjectMethodsMask(Type type) {
    int mask = ValueTypeOptimizer.ALL_METHODS_MASK;
    DeclaredTypeDescriptor typeDescriptor = type.getTypeDescriptor();
    for (MethodDescriptor method : typeDescriptor.getPolymorphicMethods()) {
      if (!method.isOrOverridesJavaLangObjectMethod()) {
        continue;
      }
      // Exclude Object methods that are either user-provided on the type
      // (RemoveDataClassSyntheticOverrides already stripped kotlinc-synthesized ones) or declared
      // final in a superclass (kotlinc does not synthesize overrides for them).
      //
      // Data classes with superclasses in other libraries keep their synthesized Object methods
      // (see RemoveDataClassSyntheticOverrides), so the mask is 0 for them.
      DeclaredTypeDescriptor enclosingType = method.getEnclosingTypeDescriptor();
      if (enclosingType.isSameBaseType(typeDescriptor)
          || (!TypeDescriptors.isJavaLangObject(enclosingType) && method.isFinal())) {
        mask &= ~ValueTypeOptimizer.getMethodMask(method);
      }
    }
    return mask;
  }

  /**
   * Returns the list of fields that should be excluded from the {@code ValueType} mixin.
   *
   * <p>This includes all non-primary constructor fields and all fields from the supertype.
   */
  private static List<FieldDescriptor> getExcludedFields(Type type) {
    ImmutableSet<String> primaryConstructorParameterNames =
        type.getPrimaryConstructor().getParameters().stream()
            .map(Variable::getName)
            .collect(toImmutableSet());
    TypeDeclaration typeDeclaration = type.getDeclaration();
    List<FieldDescriptor> excludedFields = new ArrayList<>();
    for (FieldDescriptor field : ValueTypeOptimizer.getInstanceFields(typeDeclaration)) {
      if (!primaryConstructorParameterNames.contains(field.getName())) {
        excludedFields.add(field);
      }
    }
    excludedFields.addAll(
        ValueTypeOptimizer.getAllInstanceFields(typeDeclaration.getSuperTypeDeclaration()));
    return excludedFields;
  }

  private static boolean isOptimizableStandardDataClass(TypeDeclaration typeDeclaration) {
    // TODO(b/582872366): Unify the optimizability check in this pass and
    // `RemoveDataClassSyntheticOverrides`.
    return typeDeclaration.isKotlinDataClass()
        // @JvmRecord data classes already extend java.lang.Record (which extends ValueType) and are
        // handled by ImplementRecordClasses.
        && !typeDeclaration.isJavaRecord()
        // TODO(b/576822823): Support local data classes (whose synthetic capture fields are added
        // later by ResolveCaptures).
        && !typeDeclaration.isLocal();
  }
}
