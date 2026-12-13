/*
 * Copyright 2026 Google Inc. All Rights Reserved.
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *     http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

package com.google.j2cl.transpiler.frontend.javac;

import static com.google.common.truth.Truth.assertThat;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

// J2CL: Branched from Turbine's com.google.turbine.testing.TestFds
// (//third_party/java_src/turbine/javatests/com/google/turbine/testing/TestFds.java); local changes
// are marked with "J2CL:". Keep in sync when picking up upstream fixes.

/// Utilities for inspecting open file descriptors in tests on Linux.
public final class TestFds {

  private static final Path PROC_SELF_FD = Path.of("/proc/self/fd");

  /// Returns whether `/proc/self/fd` is available on this platform.
  public static boolean isSupported() {
    return Files.isDirectory(PROC_SELF_FD);
  }

  /// Asserts that the number of open file descriptors pointing under `root` equals `expected`
  /// (no-op when `/proc/self/fd` is unavailable).
  public static void assertOpenFdsUnder(Path root, long expected) throws IOException {
    if (isSupported()) {
      assertThat(openFdCountUnder(root)).isEqualTo(expected);
    }
  }

  /// Asserts that the number of open file descriptors pointing under `root` is at most `max` (no-op
  /// when `/proc/self/fd` is unavailable).
  public static void assertOpenFdsAtMost(Path root, long max) throws IOException {
    if (isSupported()) {
      assertThat(openFdCountUnder(root)).isAtMost(max);
    }
  }

  /// Returns the number of open file descriptors in the current process pointing under `root`, or
  /// `-1` if `/proc/self/fd` is unavailable.
  public static long openFdCountUnder(Path root) throws IOException {
    if (!isSupported()) {
      return -1;
    }
    Path realRoot = root.toRealPath();
    List<Path> fds;
    try (var stream = Files.list(PROC_SELF_FD)) {
      fds = stream.toList();
    }
    long count = 0;
    for (Path fd : fds) {
      try {
        if (Files.readSymbolicLink(fd).startsWith(realRoot)) {
          count++;
        }
      } catch (IOException ignored) { // J2CL: named instead of '_' for Java 21 compatibility.
        // Ignore FDs that closed after listing (including the directory stream's own FD).
      }
    }
    return count;
  }

  private TestFds() {}
}
