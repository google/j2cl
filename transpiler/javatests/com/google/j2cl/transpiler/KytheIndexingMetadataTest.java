/*
 * Copyright 2018 Google Inc.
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
package com.google.j2cl.transpiler;

import static com.google.common.truth.Truth.assertThat;
import static com.google.j2cl.transpiler.TranspilerTester.newTesterWithDefaults;
import static com.google.j2cl.transpiler.TranspilerTester.newTesterWithKotlinDefaults;

import com.google.errorprone.annotations.CanIgnoreReturnValue;
import com.google.j2cl.transpiler.TranspilerTester.TranspileResult;
import java.util.List;
import java.util.regex.Pattern;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.junit.runners.JUnit4;

@RunWith(JUnit4.class)
public class KytheIndexingMetadataTest {

  private static final Pattern PATH_PATTERN = Pattern.compile("\"path\":\"([^\"]+)\"");

  @Test
  public void javaSource() throws Exception {
    TranspileResult result =
        newTesterWithDefaults()
            .addFile(
                "test/KytheIndexingMetadata.java",
                """
                package test;
                public class KytheIndexingMetadata {}
                """)
            .addArgs("-generatekytheindexingmetadata")
            .assertTranspileSucceeds()
            .assertNoWarnings();

    assertKytheMetadata(result.getOutputSource("test/KytheIndexingMetadata.java.js"));

    String kytheMetadata =
        assertKytheMetadata(result.getOutputSource("test/KytheIndexingMetadata.impl.java.js"));

    // Ensures there's an anchor on the name of the class declaration.
    assertImputesEdgeExists(
        kytheMetadata,
        /* sourceBegin= */ 27,
        /* sourceEnd= */ 48,
        /* targetBegin= */ 171,
        /* targetEnd= */ 192);
  }

  @Test
  public void javaSource_multibyteChars() throws Exception {
    TranspileResult result =
        newTesterWithDefaults()
            .addFile(
                "test/KytheIndexingMetadata.java",
                """
                package test;
                // °
                public class KytheIndexingMetadata {}
                """)
            .addArgs("-generatekytheindexingmetadata")
            .assertTranspileSucceeds()
            .assertNoWarnings();

    String kytheMetadata =
        assertKytheMetadata(result.getOutputSource("test/KytheIndexingMetadata.impl.java.js"));

    // Ensures there's an anchor on the name of the class declaration.
    assertImputesEdgeExists(
        kytheMetadata,
        /* sourceBegin= */ 33,
        /* sourceEnd= */ 54,
        /* targetBegin= */ 171,
        /* targetEnd= */ 192);
  }

  @Test
  public void kotlinSource() throws Exception {
    TranspileResult result =
        newTesterWithKotlinDefaults()
            .addFile(
                "test/KytheIndexingMetadata.kt",
                """
                package test
                class KytheIndexingMetadata {}
                """)
            .addArgs("-generatekytheindexingmetadata")
            .assertTranspileSucceeds()
            .assertNoWarnings();

    assertKytheMetadata(result.getOutputSource("test/KytheIndexingMetadata.java.js"));

    String kytheMetadata =
        assertKytheMetadata(result.getOutputSource("test/KytheIndexingMetadata.impl.java.js"));

    // Ensures there's an anchor on the name of the class declaration.
    assertImputesEdgeExists(
        kytheMetadata,
        /* sourceBegin= */ 19,
        /* sourceEnd= */ 40,
        /* targetBegin= */ 189,
        /* targetEnd= */ 210);
  }

  @Test
  public void kotlinSource_multibyteChars() throws Exception {
    TranspileResult result =
        newTesterWithKotlinDefaults()
            .addFile(
                "test/KytheIndexingMetadata.kt",
                """
                package test
                // °
                class KytheIndexingMetadata {}
                """)
            .addArgs("-generatekytheindexingmetadata")
            .assertTranspileSucceeds()
            .assertNoWarnings();

    assertKytheMetadata(result.getOutputSource("test/KytheIndexingMetadata.java.js"));

    String kytheMetadata =
        assertKytheMetadata(result.getOutputSource("test/KytheIndexingMetadata.impl.java.js"));

    // Ensures there's an anchor on the name of the class declaration.
    assertImputesEdgeExists(
        kytheMetadata,
        /* sourceBegin= */ 25,
        /* sourceEnd= */ 46,
        /* targetBegin= */ 189,
        /* targetEnd= */ 210);
  }

  @Test
  public void kotlinSource_crossFileInline() throws Exception {
    TranspileResult result =
        newTesterWithKotlinDefaults()
            .addFile(
                "test/Helper.kt",
                """
                package test
                // °
                inline fun helper(block: () -> Int): Int {
                  val x = block()
                  return x + 1
                }
                """)
            .addFile(
                "test/Caller.kt",
                """
                package test
                fun callHelper(): Int = helper { 1 }
                """)
            .addArgs("-generatekytheindexingmetadata")
            .assertTranspileSucceeds()
            .assertNoWarnings();

    List<String> lines = result.getOutputSource("test/CallerKt.impl.java.js");
    String rawJson =
        lines.getLast().substring("// kythe.proto.metadata.GeneratedCodeInfo: ".length());
    // The inlined statement `val x = block()` maps to its UTF-8 byte offsets in Helper.kt.
    assertThat(rawJson)
        .containsMatch(
            "\"source_begin\":64,\"source_end\":79,\"target_begin\":\\d+,\"target_end\":\\d+,"
                + "\"edge\":\"/kythe/edge/imputes\","
                + "\"source_vname\":\\{\"corpus\":\"google3\",\"path\":\"[^\"]*test/Helper\\.kt\"\\}");
  }

  @CanIgnoreReturnValue
  private static String assertKytheMetadata(List<String> lines) {
    assertThat(lines).isNotEmpty();
    String kytheMetadataLine = lines.getLast();
    assertThat(kytheMetadataLine)
        .startsWith("// kythe.proto.metadata.GeneratedCodeInfo: {\"type\":\"KYTHE0\"");
    // return the JSON string without the "// kythe.proto.metadata.GeneratedCodeInfo: " prefix.
    String kytheMetadataJson =
        kytheMetadataLine.substring("// kythe.proto.metadata.GeneratedCodeInfo: ".length());
    // Snip out paths as they are not stable across different runs/evironments.
    return PATH_PATTERN.matcher(kytheMetadataJson).replaceAll("\"path\":\"<snip>\"");
  }

  private static void assertImputesEdgeExists(
      String actualMetadata, int sourceBegin, int sourceEnd, int targetBegin, int targetEnd) {
    String expectedAnchor =
        String.format(
            """
            {\
            "type":"ANCHOR_ANCHOR",\
            "source_begin":%d,\
            "source_end":%d,\
            "target_begin":%d,\
            "target_end":%d,\
            "edge":"/kythe/edge/imputes",\
            "source_vname":{"corpus":"google3","path":"<snip>"}}\
            """,
            sourceBegin, sourceEnd, targetBegin, targetEnd);
    assertThat(actualMetadata).contains(expectedAnchor);
  }
}
