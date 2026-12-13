/*
 * Copyright 2017 Google Inc. All Rights Reserved.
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

import static java.nio.charset.StandardCharsets.UTF_8;

import com.google.common.base.Supplier;
import com.google.common.primitives.UnsignedInts;
import java.io.ByteArrayInputStream;
import java.io.Closeable;
import java.io.IOError;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.channels.FileChannel;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.Iterator;
import java.util.Objects;
import java.util.zip.Inflater;
import java.util.zip.InflaterInputStream;
import java.util.zip.ZipException;
import org.jspecify.annotations.Nullable;

// J2CL: Branched from Turbine's com.google.turbine.zip.Zip
// (//third_party/java_src/turbine/java/com/google/turbine/zip/Zip.java) to lazily scan classpath
// JARs without ZipFileSystem; local changes are marked with "J2CL:". Keep in sync when picking up
// upstream fixes.

/// A fast, minimal, and somewhat garbage zip implementation. This exists because graal [doesn't yet
/// support](http://mail.openjdk.java.net/pipermail/graal-dev/2017-August/005039.html)
/// [java.util.zip.ZipFile], and [java.util.zip.ZipInputStream] doesn't have the performance we'd
/// like (\*). If you're reading this, you almost certainly want `ZipFile` instead.
///
/// If you're reading this because you're fixing a bug, sorry.
///
/// (\*) A benchmark that iterates over all of the entries in rt.jar takes 6.97ms to run with this
/// implementation and 202.99ms with ZipInputStream. (Those are averages across 100 reps, and I
/// verified they're doing the same work.) This is likely largely due to ZipInputStream reading the
/// entire file from the beginning to scan the local headers, whereas this implementation (and
/// ZipFile) only read the central directory. Iterating over the entries (but not reading the data)
/// is an interesting benchmark because we typically only read ~10% of the compile-time classpath,
/// so most time is spent just scanning entry names. And rt.jar is an interesting test case because
/// every compilation has to read it, and it dominates the size of the classpath for small
/// compilations.
///
/// Implementation notes:
///
/// - Leading garbage may be supported, since the archive is read backwards using the central
///   directory. Archives modified with zip -A may not be supported. Trailing garbage is not
///   supported.
/// - UTF-8 is the only supported encoding.
/// - STORED and DEFLATE are the only supported compression methods.
/// - Zip files larger than Integer.MAX_VALUE bytes are not supported.
/// - The only supported ZIP64 field is ENDTOT. This implementation assumes that the ZIP64 end
///   header is present only if ENDTOT in EOCD header is 0xFFFF.
public final class Zip {

  static final int ZIP64_ENDSIG = 0x06064b50;
  static final int ZIP64_LOCSIG = 0x07064b50;

  static final int LOCHDR = 30; // LOC header size
  static final int CENHDR = 46; // CEN header size
  static final int ENDHDR = 22; // END header size
  static final int ZIP64_LOCHDR = 20; // ZIP64 end locator header size
  static final int ZIP64_ENDHDR = 56; // ZIP64 end header size

  static final int ENDTOT = 10; // total number of entries
  static final int ENDSIZ = 12; // central directory size in bytes
  static final int ENDOFF = 16; // central directory offset
  static final int ENDCOM = 20; // zip file comment length

  static final int CENFLG = 8; // J2CL: general purpose bit flag (for encrypted-entry detection)
  static final int CENHOW = 10; // compression method
  static final int CENLEN = 24; // uncompressed size
  static final int CENSIZ = 20; // compressed size
  static final int CENNAM = 28; // filename length
  static final int CENEXT = 30; // extra field length
  static final int CENCOM = 32; // comment length
  static final int CENOFF = 42; // LOC header offset

  static final int LOCEXT = 28; // extra field length

  static final int ZIP64_ENDSIZ = 40; // central directory size in bytes
  static final int ZIP64_ENDOFF = 48; // J2CL: central directory offset

  static final int ZIP64_MAGICCOUNT = 0xFFFF;

  static final long ZIP64_MAGICVAL = 0xFFFFFFFFL;

  private static ByteBuffer readFully(FileChannel chan, long offset, int length)
      throws IOException {
    // J2CL: Report negative offsets computed from corrupt size or offset fields as ZipException
    // (instead of FileChannel's IllegalArgumentException), before allocating the buffer.
    if (offset < 0) {
      throw new ZipException("invalid zip offset: " + offset);
    }
    ByteBuffer buf = ByteBuffer.allocate(length);
    long pos = offset;
    while (buf.hasRemaining()) {
      int read = chan.read(buf, pos);
      if (read == -1) {
        throw new ZipException("unexpected EOF");
      }
      pos += read;
    }
    return buf.flip().order(ByteOrder.LITTLE_ENDIAN);
  }

  // J2CL: Always use positional reads instead of FileChannel.map (mmap). In persistent/multiplex
  // Blaze workers, MappedByteBuffers stay mapped until GC, which locks JARs on Windows, risks
  // SIGBUS on truncated files, and accumulates VMAs across builds; avoiding mmap also keeps
  // cd.hasArray() == true and eliminates extra copies in forEachEntry() / entryName().
  private static ByteBuffer mapOrRead(FileChannel chan, long offset, long length)
      throws IOException {
    if (length < 0 || length > Integer.MAX_VALUE) {
      throw new ZipException("unsupported zip read length: " + length);
    }
    return readFully(chan, offset, (int) length);
  }

  /// Iterates over a zip archive.
  static class ZipIterator implements Iterator<Entry> {

    private final CentralDirectory centralDirectory;
    private final FileChannel chan;
    private int cdindex = 0;

    ZipIterator(CentralDirectory centralDirectory, FileChannel chan) {
      this.centralDirectory = centralDirectory;
      this.chan = chan;
    }

    @Override
    public boolean hasNext() {
      return cdindex < centralDirectory.cd.limit();
    }

    /// Returns a [Entry] for the current CEN entry.
    @Override
    public Entry next() {
      // TODO(cushon): technically we're supposed to throw NSEE
      ByteBuffer cd = centralDirectory.cd;
      checkSignature(centralDirectory.path, cd, cdindex, 1, 2, "CENSIG");
      int nameLength = cd.getChar(cdindex + CENNAM);
      int extLength = cd.getChar(cdindex + CENEXT);
      int commentLength = cd.getChar(cdindex + CENCOM);
      Entry entry = new Entry(centralDirectory, chan, cdindex);
      cdindex += CENHDR + nameLength + extLength + commentLength;
      return entry;
    }
  }

  /// Provides an [Iterable] of [Entry] over a zip archive.
  public static class ZipIterable implements Iterable<Entry>, Closeable {

    private final FileChannel chan;
    private final CentralDirectory centralDirectory;

    public ZipIterable(Path path) throws IOException {
      FileChannel chan = FileChannel.open(path, StandardOpenOption.READ);
      try {
        this.centralDirectory = CentralDirectory.read(path, chan);
      } catch (Throwable t) {
        try {
          chan.close();
        } catch (IOException suppressed) {
          t.addSuppressed(suppressed);
        }
        throw t;
      }
      this.chan = chan;
    }

    @Override
    public Iterator<Entry> iterator() {
      return new ZipIterator(centralDirectory, chan);
    }

    @Override
    public void close() throws IOException {
      chan.close();
    }
  }

  /// Visits the raw entry names of a zip archive, see [CentralDirectory#forEachEntry].
  @FunctionalInterface
  public interface EntryNameConsumer {
    /// Visits the entry whose central directory header is at offset `cdindex`, and whose UTF-8
    /// encoded name is `buf[offset, offset + length)`.
    void accept(int cdindex, byte[] buf, int offset, int length);
  }

  /// An entry in a zip archive.
  public static class Entry implements Supplier<byte[]> {

    private final CentralDirectory centralDirectory;
    private final FileChannel chan;
    private final int cdindex;

    Entry(CentralDirectory centralDirectory, FileChannel chan, int cdindex) {
      this.centralDirectory = centralDirectory;
      this.chan = chan;
      this.cdindex = cdindex;
    }

    /// The entry name. This is decoded on each call rather than stored, since most entries' names
    /// are only read once.
    public String name() {
      return centralDirectory.entryName(cdindex);
    }

    /// The entry data.
    public byte[] data() {
      try {
        return centralDirectory.readEntry(chan, cdindex);
      } catch (IOException e) {
        throw new IOError(e);
      }
    }

    @Override
    public byte[] get() {
      return data();
    }

    @Override
    public boolean equals(@Nullable Object obj) {
      return obj instanceof Entry that
          && cdindex == that.cdindex
          && centralDirectory.path.equals(that.centralDirectory.path);
    }

    @Override
    public int hashCode() {
      return Objects.hash(centralDirectory.path, cdindex);
    }
  }

  /// The central directory of a zip archive, read into memory without keeping the archive's
  /// [FileChannel] open.
  public static final class CentralDirectory {

    /// Reads the central directory of the zip archive at `path` from `chan`.
    public static CentralDirectory read(Path path, FileChannel chan) throws IOException {
      // Locate the EOCD
      long size = chan.size();
      if (size < ENDHDR) {
        throw new ZipException("invalid zip archive");
      }
      long eocdOffset = size - ENDHDR;
      ByteBuffer eocd = readFully(chan, eocdOffset, ENDHDR);
      int index = 0;
      int commentSize = 0;
      if (!isSignature(eocd, 0, 5, 6)) {
        // The archive may contain a zip file comment; keep looking for the EOCD.
        long start = Math.max(0, size - ENDHDR - 0xFFFF);
        eocd = readFully(chan, start, (int) (size - start));
        index = (int) ((size - start) - ENDHDR);
        while (index > 0) {
          index--;
          eocd.position(index);
          if (isSignature(eocd, index, 5, 6)) {
            commentSize = (int) ((size - start) - ENDHDR) - index;
            eocdOffset = start + index;
            break;
          }
        }
      }
      // J2CL: Report a missing EOCD as ZipException rather than AssertionError.
      if (!isSignature(eocd, index, 5, 6)) {
        throw new ZipException(path + ": bad ENDSIG");
      }
      int totalEntries = eocd.getChar(index + ENDTOT);
      long cdsize = UnsignedInts.toLong(eocd.getInt(index + ENDSIZ));
      long cdoffset = UnsignedInts.toLong(eocd.getInt(index + ENDOFF));
      int actualCommentSize = eocd.getChar(index + ENDCOM);
      if (commentSize != actualCommentSize) {
        throw new ZipException(
            String.format(
                "zip file comment length was %d, expected %d", commentSize, actualCommentSize));
      }
      // If zip64 sentinel values are present, check if the archive has a zip64 EOCD locator.
      if (totalEntries == ZIP64_MAGICCOUNT
          || cdsize == ZIP64_MAGICVAL
          || cdoffset == ZIP64_MAGICVAL) {
        // Check for a zip64 EOCD at a fixed offset, without a zip64 extensible data sector.
        long zip64eocdOffset = size - ENDHDR - ZIP64_LOCHDR - ZIP64_ENDHDR;
        // Note that zip reading is necessarily best-effort, since an archive could contain 0xFFFF
        // entries and the last entry's data could contain a ZIP64_ENDSIG. Some implementations
        // read the full EOCD records and compare them.
        long zip64cdsize = zip64cdsize(chan, size, zip64eocdOffset);
        if (zip64cdsize != -1) {
          eocdOffset = zip64eocdOffset;
          cdsize = zip64cdsize;
        } else {
          // If we couldn't find a zip64 EOCD at a fixed offset, either it doesn't exist
          // or there was a zip64 extensible data sector, so try going through the
          // locator. This approach doesn't work if data was prepended to the archive
          // without updating the offset in the locator.
          ByteBuffer zip64loc = readFully(chan, size - ENDHDR - ZIP64_LOCHDR, ZIP64_LOCHDR);
          if (zip64loc.getInt(0) == ZIP64_LOCSIG) {
            zip64eocdOffset = zip64loc.getLong(8);
            zip64cdsize = zip64cdsize(chan, size, zip64eocdOffset);
            if (zip64cdsize != -1) {
              eocdOffset = zip64eocdOffset;
              cdsize = zip64cdsize;
            }
          }
        }
      }
      ByteBuffer cd = mapOrRead(chan, eocdOffset - cdsize, cdsize);
      // J2CL: Detect data prepended without adjusting offsets (e.g. executable stubs) so
      // LazyJarIndex can fall back to JavacFileManager instead of reading entries at unadjusted
      // CENOFF offsets. Writers like singlejar store 0xFFFFFFFF in the EOCD whenever they emit
      // ZIP64 records, so compare against the ZIP64 EOCD's offset in that case.
      long recordedCdOffset =
          cdoffset == ZIP64_MAGICVAL ? zip64cdoffset(chan, size, eocdOffset) : cdoffset;
      boolean hasPrependedData = recordedCdOffset != eocdOffset - cdsize;
      return new CentralDirectory(path, cd, size, hasPrependedData);
    }

    // J2CL: Returns the central directory offset recorded in the ZIP64 EOCD record at eocdOffset,
    // or -1 if there isn't one.
    private static long zip64cdoffset(FileChannel chan, long size, long eocdOffset)
        throws IOException {
      if (eocdOffset < 0 || eocdOffset > size - ZIP64_ENDHDR) {
        return -1;
      }
      ByteBuffer zip64eocd = readFully(chan, eocdOffset, ZIP64_ENDHDR);
      return zip64eocd.getInt(0) == ZIP64_ENDSIG ? zip64eocd.getLong(ZIP64_ENDOFF) : -1;
    }

    private static long zip64cdsize(FileChannel chan, long size, long eocdOffset)
        throws IOException {
      // J2CL: Overflow-safe bounds check, since eocdOffset may come from a corrupt ZIP64 locator.
      if (eocdOffset < 0 || eocdOffset > size - ZIP64_ENDHDR) {
        return -1;
      }
      ByteBuffer zip64eocd = readFully(chan, eocdOffset, ZIP64_ENDHDR);
      if (zip64eocd.getInt(0) == ZIP64_ENDSIG) {
        return zip64eocd.getLong(ZIP64_ENDSIZ);
      }
      return -1;
    }

    private final Path path;
    private final ByteBuffer cd;
    private final long fileSize;
    // J2CL: true when the recorded CEN offset does not match the actual CEN position (e.g. a
    // prepended stub without adjusted offsets), meaning raw CENOFF values cannot be used directly.
    private final boolean hasPrependedData;

    private CentralDirectory(Path path, ByteBuffer cd, long fileSize, boolean hasPrependedData) {
      this.path = path;
      this.cd = cd;
      this.fileSize = fileSize;
      this.hasPrependedData = hasPrependedData;
    }

    public Path path() {
      return path;
    }

    /** Returns the size of the archive in bytes when the central directory was read. */
    public long fileSize() {
      return fileSize;
    }

    // J2CL: Returns whether data was prepended to the archive without adjusting its offsets.
    boolean hasPrependedData() {
      return hasPrependedData;
    }

    /**
     * Visits the raw names of every entry in the archive, in order, without decoding them. The
     * buffer passed to the consumer is the same for every entry, and may be the archive's backing
     * array, so it must not be modified or retained after {@code accept} returns. Use {@link
     * #entryName} and {@link #readEntry} to read the entry for an offset.
     */
    public void forEachEntry(EntryNameConsumer consumer) throws ZipException {
      int limit = cd.limit();
      byte[] buf;
      int base;
      if (cd.hasArray()) {
        buf = cd.array();
        base = cd.arrayOffset();
      } else {
        buf = new byte[limit];
        cd.get(0, buf);
        base = 0;
      }
      for (int cdindex = 0; cdindex < limit; ) {
        // J2CL: Like ZipFileSystem, report truncated or corrupt CEN entries (including an extra
        // field or comment extending past the central directory) as ZipException rather than
        // throwing AssertionError or IndexOutOfBoundsException or silently stopping early.
        if (limit - cdindex < CENHDR || !isSignature(cd, cdindex, 1, 2)) {
          throw new ZipException(path + ": bad CEN header at offset " + cdindex);
        }
        int nameLength = cd.getChar(cdindex + CENNAM);
        int extLength = cd.getChar(cdindex + CENEXT);
        int commentLength = cd.getChar(cdindex + CENCOM);
        int nameOffset = cdindex + CENHDR;
        if (nameLength + extLength + commentLength > limit - nameOffset) {
          throw new ZipException(path + ": truncated CEN entry at offset " + cdindex);
        }
        consumer.accept(cdindex, buf, base + nameOffset, nameLength);
        cdindex = nameOffset + nameLength + extLength + commentLength;
      }
    }

    /// Returns the decoded name of the entry whose central directory header is at offset `cdindex`.
    public String entryName(int cdindex) {
      return string(cd, cdindex + CENHDR, cd.getChar(cdindex + CENNAM));
    }

    // J2CL: added so FastClassPathFileManager can fall back to JavacFileManager on ZIP64,
    // encrypted, unsupported compression, oversized, or out-of-bounds CEN entries (e.g. in
    // external/OSS JARs) instead of failing in readEntry(); Turbine has no fallback file manager
    // and assumes standard JARs. Validates CEN metadata only (local headers on disk are checked
    // lazily when opened).
    boolean isSupportedEntry(int cdindex) {
      if ((cd.getChar(cdindex + CENFLG) & 1) != 0) {
        return false;
      }
      long offset = UnsignedInts.toLong(cd.getInt(cdindex + CENOFF));
      if (offset == ZIP64_MAGICVAL) {
        return false;
      }
      int compression = cd.getChar(cdindex + CENHOW);
      long size;
      switch (compression) {
        case 0x8 -> size = UnsignedInts.toLong(cd.getInt(cdindex + CENSIZ));
        case 0x0 -> size = UnsignedInts.toLong(cd.getInt(cdindex + CENLEN));
        default -> {
          return false;
        }
      }
      int nameLength = cd.getChar(cdindex + CENNAM);
      int extLength = cd.getChar(cdindex + CENEXT);
      // Ensure readEntry()'s initial map length and ByteBuffer.limit() fit in a positive int,
      // and the entry's minimum local header + name + data span lies within the archive.
      return (long) LOCHDR + nameLength + extLength + EXTRA_FIELD_SLACK + size <= Integer.MAX_VALUE
          && offset + LOCHDR + nameLength + size <= fileSize;
    }

    private static String string(ByteBuffer buf, int offset, int length) {
      // TODO: cushon - switch to MemorySegment#getString on JDK 27(?)+
      // MemorySegment.ofBuffer(buf).getString(offset, UTF_8, length);
      if (buf.hasArray()) {
        return new String(buf.array(), buf.arrayOffset() + offset, length, UTF_8);
      }
      byte[] bytes = new byte[length];
      buf.get(offset, bytes, 0, length);
      return new String(bytes, UTF_8);
    }

    /// Number of extra bytes to read for each file, to avoid re-mapping the data if the local
    /// header reports more extra field data than the central directory.
    private static final int EXTRA_FIELD_SLACK = 128;

    /// Reads and decompresses the data of the entry whose central directory header is at offset
    /// `cdindex` from `chan`, which must be open on [#path()].
    public byte[] readEntry(FileChannel chan, int cdindex) throws IOException {
      // Read the offset and variable lengths from the central directory and then try to map in the
      // data section in one shot.
      long offset = UnsignedInts.toLong(cd.getInt(cdindex + CENOFF));
      if (offset == ZIP64_MAGICVAL) {
        // TODO(cushon): read the offset from the 'Zip64 Extended Information Extra Field'
        throw new AssertionError(
            String.format(
                "%s: %s requires missing zip64 support, please file a bug",
                path, entryName(cdindex)));
      }
      int nameLength = cd.getChar(cdindex + CENNAM);
      int extLength = cd.getChar(cdindex + CENEXT);
      int compression = cd.getChar(cdindex + CENHOW);
      return switch (compression) {
        case 0x8 ->
            readEntry(
                chan,
                offset,
                nameLength,
                extLength,
                UnsignedInts.toLong(cd.getInt(cdindex + CENSIZ)),
                /* deflate= */ true);
        case 0x0 ->
            readEntry(
                chan,
                offset,
                nameLength,
                extLength,
                UnsignedInts.toLong(cd.getInt(cdindex + CENLEN)),
                /* deflate= */ false);
        default ->
            throw new AssertionError(
                String.format("unsupported compression mode: 0x%x", compression));
      };
    }

    private byte[] readEntry(
        FileChannel chan, long offset, int nameLength, int cenExtLength, long size, boolean deflate)
        throws IOException {
      if (size > Integer.MAX_VALUE) {
        throw new IllegalArgumentException("unsupported zip entry size: " + size);
      }
      long mapLen =
          Math.min(
              LOCHDR + nameLength + cenExtLength + size + EXTRA_FIELD_SLACK, fileSize - offset);
      ByteBuffer fc = mapOrRead(chan, offset, mapLen);
      // J2CL: Throw ZipException instead of AssertionError / IllegalArgumentException on corrupt
      // or truncated local headers so javac reports a BadClassFile error instead of crashing.
      if (fc.limit() < LOCHDR || !isSignature(fc, /* index= */ 0, 3, 4)) {
        throw new ZipException(String.format("%s: bad LOCSIG at offset %d", path, offset));
      }
      int locExtLength = fc.getChar(LOCEXT);
      if (locExtLength > cenExtLength + EXTRA_FIELD_SLACK) {
        // If the local header's extra fields don't match the central directory and we didn't
        // leave enough slack, re-map the data section with the correct extra field length.
        fc = mapOrRead(chan, offset + LOCHDR + nameLength + locExtLength, size);
      } else {
        // Otherwise seek past the local header, name, and extra fields to the data.
        long end = (long) LOCHDR + nameLength + locExtLength + size;
        if (end > fc.limit()) {
          throw new ZipException("unexpected EOF");
        }
        fc.position(LOCHDR + nameLength + locExtLength);
        fc.limit((int) end);
      }
      byte[] bytes = new byte[(int) size];
      fc.get(bytes);
      if (deflate) {
        Inflater inf = new Inflater(/* nowrap= */ true);
        try {
          bytes = new InflaterInputStream(new ByteArrayInputStream(bytes), inf).readAllBytes();
        } finally {
          inf.end();
        }
      }
      return bytes;
    }
  }

  static void checkSignature(Path path, ByteBuffer buf, int index, int i, int j, String name) {
    if (!isSignature(buf, index, i, j)) {
      throw new AssertionError(
          String.format(
              "%s: bad %s (expected: 0x%02x%02x%02x%02x, actual: 0x%08x)",
              path, name, i, j, (int) 'K', (int) 'P', buf.getInt(index)));
    }
  }

  static boolean isSignature(ByteBuffer buf, int index, int i, int j) {
    return (buf.get(index) == 'P')
        && (buf.get(index + 1) == 'K')
        && (buf.get(index + 2) == i)
        && (buf.get(index + 3) == j);
  }

  private Zip() {}
}
