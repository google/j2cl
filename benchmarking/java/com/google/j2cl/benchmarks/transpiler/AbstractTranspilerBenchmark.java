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
package com.google.j2cl.benchmarks.transpiler;

import com.google.j2cl.benchmarking.framework.AbstractBenchmark;
import com.google.j2cl.transpiler.TranspilerTester;
import com.google.j2cl.transpiler.TranspilerTester.TranspileResult;

/** Base class for compiler benchmarks that clean up temporary files after each iteration. */
public abstract class AbstractTranspilerBenchmark extends AbstractBenchmark {

  private TranspileResult result;

  @Override
  public boolean isLongRunning() {
    return true;
  }

  @Override
  public Object run() {
    result = createTester().assertTranspileSucceeds();
    return result;
  }

  @Override
  public void tearDown() {
    if (result != null) {
      result.deleteTempFiles();
      result = null;
    }
  }

  protected abstract TranspilerTester createTester();
}
