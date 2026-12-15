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
package packageprivatemethods.package2;

import packageprivatemethods.package1.ChildOfSubParent;

public abstract class SubChildOfSubParent extends ChildOfSubParent {
  // Overrides both ChildOfSubParent.overrideInParentExposedInChild (public, package1) and
  // SubParent.overrideInParentExposedInChild (package-private, package2).
  @Override
  public int overrideInParentExposedInChild(int a) {
    return a + 2;
  }

  // Overrides SubChildOfSubParent.overrideInParentExposedInChild in the same package;
  // does not need another visibility bridge.
  public abstract static class SubSubChild extends SubChildOfSubParent {
    @Override
    public int overrideInParentExposedInChild(int a) {
      return a + 3;
    }
  }
}
