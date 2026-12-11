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
package com.google.j2cl.common.visitor;

/**
 * Whether a processor visits the nested, local and anonymous types that it reaches from the code
 * that declares them.
 */
public enum NestedTypeTraversal {
  /**
   * The processor did not declare whether it visits nested types. Traversals that start at a
   * compilation unit visit them; other traversals fail when they reach one.
   */
  UNSPECIFIED,
  /** Nested types are visited. */
  VISIT,
  /**
   * Visits the traversal root and the top-level types of a compilation unit, but no types nested in
   * them.
   */
  SKIP
}
