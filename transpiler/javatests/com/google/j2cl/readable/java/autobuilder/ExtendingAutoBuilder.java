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
package autobuilder;

import com.google.auto.value.AutoBuilder;

public record ExtendingAutoBuilder(boolean booleanField, String stringField) {

  public static Builder builder() {
    return new AutoBuilder_ExtendingAutoBuilder_Builder();
  }

  @AutoBuilder
  public abstract static class Builder extends BaseBuilder<ExtendingAutoBuilder> {
    public abstract Builder setBooleanField(boolean x);

    public abstract Builder setStringField(String x);

    @Override
    public abstract ExtendingAutoBuilder build();
  }
}
