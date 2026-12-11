/*
 * Copyright 2026 Google Inc.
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
package autobuilder_inc;

import com.google.auto.value.AutoBuilder;

record CompositeA(
    int intField,
    boolean booleanField,
    String stringField,
    Double doubleField,
    ComponentA componentField) {
  static Builder builder() {
    return new AutoBuilder_CompositeA_Builder();
  }

  @AutoBuilder
  abstract static class Builder {
    abstract Builder setIntField(int intField);

    abstract Builder setBooleanField(boolean booleanField);

    abstract Builder setStringField(String stringField);

    abstract Builder setDoubleField(Double doubleField);

    abstract Builder setComponentField(ComponentA componentField);

    abstract CompositeA build();
  }
}
