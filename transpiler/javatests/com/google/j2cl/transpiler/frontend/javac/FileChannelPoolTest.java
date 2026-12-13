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
import static java.nio.charset.StandardCharsets.UTF_8;
import static org.junit.Assert.assertThrows;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.channels.ClosedChannelException;
import java.nio.channels.FileChannel;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

// J2CL: Branched from Turbine's com.google.turbine.binder.FileChannelPoolTest
// (//third_party/java_src/turbine/javatests/com/google/turbine/binder/FileChannelPoolTest.java).
// Keep in sync when picking up upstream fixes.

public class FileChannelPoolTest {

  @Rule public final TemporaryFolder temporaryFolder = new TemporaryFolder();

  private static FileChannelPool.Lease acquire(FileChannelPool pool, Path path) throws IOException {
    return pool.acquire(path, Files.size(path));
  }

  private Path writeFile(String filename, byte[] contents) throws IOException {
    Path path = temporaryFolder.newFile(filename).toPath();
    Files.write(path, contents);
    return path;
  }

  private Path writeFile(String filename, String contents) throws IOException {
    return writeFile(filename, contents.getBytes(UTF_8));
  }

  @Test
  public void lruEviction() throws IOException {
    Path f0 = writeFile("f0", "0000");
    Path f1 = writeFile("f1", "1111");
    Path f2 = writeFile("f2", "2222");

    FileChannel ch0;
    FileChannel ch1;
    FileChannel ch2;
    try (FileChannelPool pool = new FileChannelPool(2)) {
      try (FileChannelPool.Lease l0 = acquire(pool, f0)) {
        ch0 = l0.channel();
      }
      try (FileChannelPool.Lease l1 = acquire(pool, f1)) {
        ch1 = l1.channel();
      }
      assertThat(pool.cachedCount()).isEqualTo(2);
      assertThat(ch0.isOpen()).isTrue();
      assertThat(ch1.isOpen()).isTrue();

      // Re-acquiring f0 hits the cache and promotes f0 ahead of f1 in LRU order.
      try (FileChannelPool.Lease l0Again = acquire(pool, f0)) {
        assertThat(l0Again.channel()).isSameInstanceAs(ch0);
      }

      // Acquiring f2 evicts f1 (least recently used), keeping f0 and f2 open.
      try (FileChannelPool.Lease l2 = acquire(pool, f2)) {
        ch2 = l2.channel();
      }
      assertThat(pool.cachedCount()).isEqualTo(2);
      assertThat(ch1.isOpen()).isFalse();
      assertThat(ch0.isOpen()).isTrue();
      assertThat(ch2.isOpen()).isTrue();
    }

    assertThat(ch0.isOpen()).isFalse();
    assertThat(ch2.isOpen()).isFalse();
  }

  @Test
  public void overshootAndIdleEviction() throws IOException {
    Path f0 = writeFile("f0", "0000");
    Path f1 = writeFile("f1", "1111");
    Path f2 = writeFile("f2", "2222");
    Path f3 = writeFile("f3", "3333");

    try (FileChannelPool pool = new FileChannelPool(2)) {
      FileChannelPool.Lease l0 = acquire(pool, f0);
      FileChannel ch0 = l0.channel();
      FileChannel ch1;
      try (FileChannelPool.Lease l1 = acquire(pool, f1)) {
        ch1 = l1.channel();
      }

      // f0 is eldest but actively leased; f1 is idle and should be evicted instead.
      FileChannelPool.Lease l2 = acquire(pool, f2);
      FileChannel ch2 = l2.channel();
      assertThat(pool.cachedCount()).isEqualTo(2);
      assertThat(ch1.isOpen()).isFalse();
      assertThat(ch0.isOpen()).isTrue();
      assertThat(ch2.isOpen()).isTrue();

      // Now all cached entries are actively leased; acquiring f3 temporarily overshoots maxOpen.
      FileChannelPool.Lease l3 = acquire(pool, f3);
      FileChannel ch3 = l3.channel();
      assertThat(pool.cachedCount()).isEqualTo(3);
      assertThat(ch0.isOpen()).isTrue();
      assertThat(ch2.isOpen()).isTrue();
      assertThat(ch3.isOpen()).isTrue();
      assertThat(ch0.read(ByteBuffer.allocate(4), 0)).isEqualTo(4);

      // Releasing l0 closes f0 immediately to bring the pool back to maxOpen.
      l0.close();
      assertThat(pool.cachedCount()).isEqualTo(2);
      assertThat(ch0.isOpen()).isFalse();
      assertThat(ch2.isOpen()).isTrue();
      assertThat(ch3.isOpen()).isTrue();

      l2.close();
      l3.close();
      assertThat(pool.cachedCount()).isEqualTo(2);
      assertThat(ch2.isOpen()).isTrue();
      assertThat(ch3.isOpen()).isTrue();
    }
  }

  @Test
  public void closeDefersActiveLeaseAndRejectsFutureAcquires() throws IOException {
    Path f0 = writeFile("f0", "0000");
    Path f1 = writeFile("f1", "1111");
    Path f2 = writeFile("f2", "2222");

    FileChannelPool pool = new FileChannelPool(2);
    FileChannelPool.Lease l0 = acquire(pool, f0);
    FileChannel ch0 = l0.channel();
    FileChannel ch1;
    try (FileChannelPool.Lease l1 = acquire(pool, f1)) {
      ch1 = l1.channel();
    }

    pool.close();
    assertThat(pool.cachedCount()).isEqualTo(0);
    assertThat(ch1.isOpen()).isFalse();
    assertThat(ch0.isOpen()).isTrue();
    assertThrows(ClosedChannelException.class, () -> acquire(pool, f2));

    l0.close();
    assertThat(ch0.isOpen()).isFalse();
    // Double-close on FileChannelPool is idempotent.
    pool.close();
  }

  @Test
  public void replacingClosedChannelWhileLeasedDoesNotEvictReplacement() throws IOException {
    Path f0 = writeFile("f0", "0000");
    Path f1 = writeFile("f1", "1111");

    FileChannel ch1;
    try (FileChannelPool pool = new FileChannelPool(1)) {
      FileChannelPool.Lease staleLease = acquire(pool, f0);
      FileChannel ch0 = staleLease.channel();
      // Simulate another thread's interrupt closing the shared channel while staleLease is active.
      ch0.close();

      // Acquiring f0 again sees the closed channel, drops it, and opens a healthy replacement.
      FileChannelPool.Lease freshLease = acquire(pool, f0);
      ch1 = freshLease.channel();
      assertThat(ch1).isNotSameInstanceAs(ch0);
      assertThat(ch1.isOpen()).isTrue();

      // Trigger temporary overshoot (lru.size() == 2 > maxOpen == 1) while freshLease is active.
      FileChannelPool.Lease otherLease = acquire(pool, f1);
      assertThat(pool.cachedCount()).isEqualTo(2);

      // Releasing staleLease must not remove freshLease's replacement entry from lru.
      staleLease.close();
      assertThat(ch1.isOpen()).isTrue();
      assertThat(pool.cachedCount()).isEqualTo(2);

      // Releasing otherLease drains the overshoot, leaving ch1 cached in lru.
      otherLease.close();
      freshLease.close();
      assertThat(pool.cachedCount()).isEqualTo(1);
      assertThat(ch1.isOpen()).isTrue();
      try (FileChannelPool.Lease reused = acquire(pool, f0)) {
        assertThat(reused.channel()).isSameInstanceAs(ch1);
      }
    }
    assertThat(ch1.isOpen()).isFalse();
  }

  @Test
  public void acquireRejectsChangedFileSize() throws IOException {
    Path file = writeFile("mutated", "short");
    long originalSize = Files.size(file);
    Files.writeString(file, "rewritten with a different length");

    try (FileChannelPool pool = new FileChannelPool(2)) {
      IOException e = assertThrows(IOException.class, () -> pool.acquire(file, originalSize));
      assertThat(e).hasMessageThat().contains("classpath jar changed after it was scanned");
      assertThat(pool.cachedCount()).isEqualTo(0);
    }
  }

  @Test
  public void concurrentReadsUnderEviction() throws Exception {
    int fileCount = 40;
    int maxOpen = 4;
    List<Path> files = new ArrayList<>();
    List<byte[]> expectedBytes = new ArrayList<>();
    for (int i = 0; i < fileCount; i++) {
      byte[] data = ("payload-for-file-" + i + "-" + "x".repeat(i * 17)).getBytes(UTF_8);
      files.add(writeFile("concurrent_" + i, data));
      expectedBytes.add(data);
    }

    int threads = 16;
    ExecutorService executor = Executors.newFixedThreadPool(threads);
    try (FileChannelPool pool = new FileChannelPool(maxOpen)) {
      CountDownLatch start = new CountDownLatch(1);
      List<Future<?>> futures = new ArrayList<>();
      for (int t = 0; t < threads; t++) {
        int seed = t;
        futures.add(
            executor.submit(() -> {
              Random random = new Random(seed * 997L + 1);
              start.await();
              for (int iter = 0; iter < 150; iter++) {
                int idx = random.nextInt(fileCount);
                byte[] expected = expectedBytes.get(idx);
                byte[] actual =
                    pool.read(
                        files.get(idx),
                        expected.length,
                        chan -> {
                          ByteBuffer buf = ByteBuffer.allocate(expected.length);
                          while (buf.hasRemaining()) {
                            int n = chan.read(buf, buf.position());
                            assertThat(n).isGreaterThan(0);
                          }
                          return buf.array();
                        });
                assertThat(actual).isEqualTo(expected);
              }
              return null;
            }));
      }
      start.countDown();
      for (Future<?> f : futures) {
        f.get();
      }
      assertThat(pool.cachedCount()).isAtMost(maxOpen);
    } finally {
      executor.shutdownNow();
    }
  }
}
