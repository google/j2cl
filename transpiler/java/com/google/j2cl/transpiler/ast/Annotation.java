/*
 * Copyright 2025 Google Inc.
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

import com.google.auto.value.AutoValue;
import com.google.common.collect.ImmutableList;
import com.google.common.collect.ImmutableMap;
import com.google.errorprone.annotations.CanIgnoreReturnValue;
import com.google.j2cl.transpiler.ast.TypeDeclaration.Kind;
import java.util.Map;
import javax.annotation.Nullable;

/** Represents an annotation instance and its element values. */
@AutoValue
public abstract class Annotation {

  public abstract DeclaredTypeDescriptor getTypeDescriptor();

  public abstract ImmutableMap<String, AnnotationValue> getValues();

  @Nullable
  public String getStringValue(String elementName) {
    AnnotationValue value = getValues().get(elementName);
    if (value instanceof StringLiteral stringLiteral) {
      return stringLiteral.getValue();
    }
    checkState(value == null);
    return null;
  }

  public ImmutableList<String> getStringArrayValue(String elementName) {
    AnnotationValue value = getValues().get(elementName);
    if (value instanceof ArrayConstant arrayConstant) {
      return arrayConstant.getValueExpressions().stream()
          .map(v -> ((StringLiteral) v).getValue())
          .collect(toImmutableList());
    }
    checkState(value == null);
    return ImmutableList.of();
  }

  @Nullable
  public Boolean getBooleanValue(String elementName) {
    AnnotationValue value = getValues().get(elementName);
    if (value instanceof BooleanLiteral booleanLiteral) {
      return booleanLiteral.getValue();
    }
    checkState(value == null);
    return null;
  }

  public boolean getBooleanValue(String elementName, boolean defaultValue) {
    Boolean value = getBooleanValue(elementName);
    return value != null ? value : defaultValue;
  }

  @Nullable
  public <T extends Enum<T>> T getEnumValue(String elementName, Class<T> enumClass) {
    AnnotationValue value = getValues().get(elementName);
    if (value instanceof EnumConstant enumConstant) {
      return Enum.valueOf(enumClass, enumConstant.fieldDescriptor().getName());
    }
    checkState(value == null);
    return null;
  }

  public static Builder builderFrom(String qualifiedName) {
    return builder()
        .setTypeDescriptor(
            TypeDeclaration.builder()
                .setKind(Kind.INTERFACE)
                .setAnnotation(true)
                .setQualifiedSourceName(qualifiedName)
                .build()
                .toDescriptor());
  }

  public static Builder builder() {
    return new AutoValue_Annotation.Builder();
  }

  /** Builder for Annotation. */
  @AutoValue.Builder
  public abstract static class Builder {
    public abstract DeclaredTypeDescriptor getTypeDescriptor();

    public abstract Builder setTypeDescriptor(DeclaredTypeDescriptor typeDescriptor);

    @CanIgnoreReturnValue
    public Builder addValue(String elementName, AnnotationValue value) {
      valuesBuilder().put(elementName, value);
      return this;
    }

    @CanIgnoreReturnValue
    public Builder addAllValues(Iterable<? extends Map.Entry<String, AnnotationValue>> values) {
      valuesBuilder().putAll(values);
      return this;
    }

    abstract ImmutableMap.Builder<String, AnnotationValue> valuesBuilder();

    public Annotation build() {
      // TODO(b/399477543): Some annotations are not recognized as annotations by javac. Fix this,
      // then throw an exception here if the type is not an annotation.
      // checkState(getTypeDescriptor().isAnnotation(), "Annotation must be an annotation type.");
      return autoBuild();
    }

    abstract Annotation autoBuild();
  }
}
