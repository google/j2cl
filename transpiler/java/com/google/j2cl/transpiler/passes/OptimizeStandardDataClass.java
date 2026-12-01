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
        .filter(t -> t.isKotlinDataClass() && !t.isJavaRecord())
        .forEach(type ->
            ValueTypeOptimizer.optimizeAsValueType(
                type, getObjectMethodsMask(type), getExcludedFields(type)));
  }

  /**
   * Returns the mask of {@code Object} methods that {@code ValueType} should implement: the ones
   * that are neither declared on the type nor declared final in a superclass.
   *
   * <p>This pass has no optimizability check of its own and relies on this mask instead. A data
   * class is only missing an {@code Object} method if {@code RemoveDataClassSyntheticOverrides}
   * removed it, or if a superclass declares it final and kotlinc never synthesized it. With the
   * final ones excluded, the mask covers exactly what the frontend removed, so it is 0 for every
   * data class the frontend skipped.
   */
  private static int getObjectMethodsMask(Type type) {
    int mask = ValueTypeOptimizer.ALL_METHODS_MASK;
    DeclaredTypeDescriptor typeDescriptor = type.getTypeDescriptor();
    for (MethodDescriptor method : typeDescriptor.getPolymorphicMethods()) {
      if (!method.isOrOverridesJavaLangObjectMethod()) {
        continue;
      }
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
}
