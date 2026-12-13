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

import static com.google.common.base.Preconditions.checkArgument;
import static com.google.common.base.Preconditions.checkState;

import com.google.common.annotations.VisibleForTesting;
import com.google.errorprone.annotations.concurrent.GuardedBy;
import java.io.Closeable;
import java.io.IOException;
import java.nio.channels.ClosedChannelException;
import java.nio.channels.FileChannel;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.jspecify.annotations.Nullable;

// J2CL: Branched from Turbine's com.google.turbine.binder.FileChannelPool
// (//third_party/java_src/turbine/java/com/google/turbine/binder/FileChannelPool.java); local
// changes are marked with "J2CL:". Keep in sync when picking up upstream fixes.

/// A bounded, thread-safe LRU pool of read-only [FileChannel]s.
///
/// Channels are leased for the duration of an entry read with reference counting so that LRU
/// eviction or [#close()] never closes a channel while another thread is reading from it.
final class FileChannelPool implements Closeable {

  /// Reads from a leased [FileChannel].
  @FunctionalInterface
  interface ChannelReader<T> {
    T read(FileChannel channel) throws IOException;
  }

  /// Default maximum number of open channels retained in the pool.
  static final int DEFAULT_MAX_OPEN = 32;

  private final int maxOpen;

  // Access-ordered so the first entry is the least recently used.
  // Invariant: whenever lru.size() > maxOpen, every entry in lru has refCount > 0.
  @GuardedBy("this")
  private final LinkedHashMap<Path, PooledChannel> lru =
      new LinkedHashMap<>(16, /* loadFactor= */ 0.75f, /* accessOrder= */ true);

  @GuardedBy("this")
  private boolean closed;

  FileChannelPool() {
    this(DEFAULT_MAX_OPEN);
  }

  @VisibleForTesting
  FileChannelPool(int maxOpen) {
    checkArgument(maxOpen >= 1, "maxOpen must be positive: %s", maxOpen);
    this.maxOpen = maxOpen;
  }

  @Override
  public void close() throws IOException {
    List<FileChannel> toClose = new ArrayList<>();
    synchronized (this) {
      if (closed) {
        return;
      }
      closed = true;
      for (PooledChannel entry : lru.values()) {
        if (entry.refCount == 0) {
          toClose.add(entry.channel);
        }
      }
      lru.clear();
    }
    IOException first = null;
    for (FileChannel channel : toClose) {
      try {
        channel.close();
      } catch (IOException e) {
        if (first == null) {
          first = e;
        } else {
          first.addSuppressed(e);
        }
      }
    }
    if (first != null) {
      throw first;
    }
  }

  /// Leases a channel for `path` (verifying its size matches `expectedSize`) and invokes `reader`.
  <T> T read(Path path, long expectedSize, ChannelReader<T> reader) throws IOException {
    try (Lease lease = acquire(path, expectedSize)) {
      return reader.read(lease.channel());
    }
  }

  @VisibleForTesting
  Lease acquire(Path path, long expectedSize) throws IOException {
    synchronized (this) {
      if (closed) {
        throw new ClosedChannelException();
      }
      PooledChannel existing = lru.get(path);
      if (existing != null) {
        if (existing.channel.isOpen()) {
          existing.refCount++;
          return new Lease(existing);
        }
        // The cached channel was closed externally (e.g. by thread interruption). Drop it so we
        // open a fresh channel below; any active leases will release their own stale entry.
        lru.remove(path, existing);
      }
    }

    FileChannel opened = FileChannel.open(path, StandardOpenOption.READ);
    PooledChannel leased;
    FileChannel toClose = null;
    try {
      long actualSize = opened.size();
      if (actualSize != expectedSize) {
        throw new IOException(
            String.format(
                "classpath jar changed after it was scanned: %s (expected %d bytes, got %d)",
                path, expectedSize, actualSize));
      }
      synchronized (this) {
        if (closed) {
          throw new ClosedChannelException();
        }
        // Re-check after re-acquiring the lock because another thread may have opened and cached a
        // channel for this path while we were opening it outside the monitor.
        PooledChannel existing = lru.get(path);
        if (existing != null && existing.channel.isOpen()) {
          existing.refCount++;
          leased = existing;
          toClose = opened;
        } else {
          leased = new PooledChannel(path, opened);
          lru.put(path, leased);
          if (lru.size() > maxOpen) {
            toClose = evictOneIdle();
          }
        }
      }
    } catch (Throwable t) {
      try {
        opened.close();
      } catch (IOException suppressed) {
        t.addSuppressed(suppressed);
      }
      throw t;
    }

    if (toClose != null) {
      closeQuietly(toClose);
    }
    return new Lease(leased);
  }

  @VisibleForTesting
  synchronized int cachedCount() {
    return lru.size();
  }

  @GuardedBy("this")
  private @Nullable FileChannel evictOneIdle() {
    Iterator<Map.Entry<Path, PooledChannel>> it = lru.entrySet().iterator();
    while (it.hasNext()) {
      PooledChannel candidate = it.next().getValue();
      if (candidate.refCount == 0) {
        it.remove();
        return candidate.channel;
      }
    }
    // All cached channels are actively leased; allow temporary overshoot until a lease releases.
    return null;
  }

  private void release(PooledChannel entry) {
    FileChannel toClose = null;
    synchronized (this) {
      checkState(entry.refCount > 0, "refCount underflow for %s", entry.path);
      entry.refCount--;
      if (entry.refCount == 0) {
        if (closed) {
          // Pool was closed while this lease was active; close the channel now that it is idle.
          toClose = entry.channel;
        } else if (!entry.channel.isOpen()) {
          // Channel was closed externally (e.g. by thread interruption); drop the poisoned entry.
          lru.remove(entry.path, entry);
        } else if (lru.size() > maxOpen) {
          // Pool temporarily overshot maxOpen while all entries were active; evict this one now.
          if (lru.remove(entry.path, entry)) {
            toClose = entry.channel;
          }
        }
      }
    }
    if (toClose != null) {
      closeQuietly(toClose);
    }
  }

  private static void closeQuietly(FileChannel channel) {
    try {
      channel.close();
    } catch (IOException ignored) { // J2CL: named instead of '_' for Java 21 compatibility.
      // Best-effort close of an evicted, duplicate, or deferred read-only channel.
    }
  }

  private static final class PooledChannel {
    final Path path;
    final FileChannel channel;
    int refCount = 1;

    PooledChannel(Path path, FileChannel channel) {
      this.path = path;
      this.channel = channel;
    }
  }

  /// A lease on a pooled channel. Each lease is confined to a single thread and must be closed
  /// after the read completes.
  @VisibleForTesting
  final class Lease implements AutoCloseable {
    private final PooledChannel entry;

    private Lease(PooledChannel entry) {
      this.entry = entry;
    }

    FileChannel channel() {
      return entry.channel;
    }

    @Override
    public void close() {
      release(entry);
    }
  }
}
