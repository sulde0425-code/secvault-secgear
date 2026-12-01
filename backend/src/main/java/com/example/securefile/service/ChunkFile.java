package com.example.securefile.service;

import com.example.securefile.secgear.ChunkSession;

import java.io.*;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Base64;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;
import java.util.zip.ZipOutputStream;

final class ChunkFile {
    static final String EXTENSION = ".p3";
    static final String FORMAT = "P3-v1";
    private static final int MAGIC = 0x53565033;
    private static final int CHUNK = ChunkSession.CHUNK_SIZE;
    private static final int IV = 12;
    private static final int TAG = 16;

    static long write(Path target, ChunkSession session, InputStream source, String zipName) throws IOException {
        try (DataOutputStream out = new DataOutputStream(new BufferedOutputStream(Files.newOutputStream(target)))) {
            out.writeInt(MAGIC);
            ChunkOutput chunks = new ChunkOutput(out, session);
            if (zipName == null) {
                source.transferTo(chunks);
            } else {
                try (ZipOutputStream zip = new ZipOutputStream(chunks)) {
                    zip.putNextEntry(new ZipEntry(zipName));
                    source.transferTo(zip);
                    zip.closeEntry();
                }
            }
            chunks.flushChunk();
            out.writeInt(0);
            session.finish();
            return chunks.written;
        }
    }

    static byte[] read(Path path, ChunkSession session, boolean compressed, int size, long encodedSize) throws IOException {
        try (DataInputStream in = new DataInputStream(new BufferedInputStream(Files.newInputStream(path)))) {
            if (in.readInt() != MAGIC) throw new IOException("Invalid container header");
            ChunkInput chunks = new ChunkInput(in, session, size, encodedSize);
            byte[] data;
            if (compressed) {
                try (ZipInputStream zip = new ZipInputStream(chunks)) {
                    if (zip.getNextEntry() == null) throw new IOException("Missing ZIP entry");
                    data = readExact(zip, size);
                    if (zip.getNextEntry() != null) throw new IOException("Unexpected ZIP entry");
                    chunks.transferTo(OutputStream.nullOutputStream());
                }
            } else {
                data = readExact(chunks, size);
            }
            session.finish();
            return data;
        }
    }

    private static byte[] readExact(InputStream in, int size) throws IOException {
        byte[] data = new byte[size];
        new DataInputStream(in).readFully(data);
        if (in.read() != -1) throw new IOException("Unexpected file length");
        return data;
    }

    private static final class ChunkOutput extends OutputStream {
        private final DataOutputStream out;
        private final ChunkSession session;
        private final byte[] buffer = new byte[CHUNK];
        private int used;
        private long written;

        ChunkOutput(DataOutputStream out, ChunkSession session) {
            this.out = out;
            this.session = session;
        }

        @Override
        public void write(int value) throws IOException {
            buffer[used++] = (byte) value;
            if (used == CHUNK) flushChunk();
        }

        @Override
        public void write(byte[] data, int offset, int length) throws IOException {
            java.util.Objects.checkFromIndexSize(offset, length, data.length);
            while (length > 0) {
                int count = Math.min(CHUNK - used, length);
                System.arraycopy(data, offset, buffer, used, count);
                used += count;
                offset += count;
                length -= count;
                if (used == CHUNK) flushChunk();
            }
        }

        void flushChunk() throws IOException {
            if (used == 0) return;
            byte[] plain = used == CHUNK ? buffer : java.util.Arrays.copyOf(buffer, used);
            String[] parts = session.encrypt(plain).split(":", -1);
            if (parts.length != 3) throw new IOException("Invalid encrypted chunk");
            byte[] iv = Base64.getDecoder().decode(parts[0]);
            byte[] tag = Base64.getDecoder().decode(parts[1]);
            byte[] cipher = Base64.getDecoder().decode(parts[2]);
            if (iv.length != IV || tag.length != TAG || cipher.length != used)
                throw new IOException("Invalid encrypted chunk lengths");
            out.writeInt(used);
            out.write(iv);
            out.write(tag);
            out.write(cipher);
            written += used;
            used = 0;
        }
    }

    private static final class ChunkInput extends InputStream {
        private final DataInputStream in;
        private final ChunkSession session;
        private final long limit;
        private ByteArrayInputStream buffer = new ByteArrayInputStream(new byte[0]);
        private boolean ended;
        private boolean lastChunk;
        private long processed;

        ChunkInput(DataInputStream in, ChunkSession session, int originalSize, long encodedSize) throws IOException {
            this.in = in;
            this.session = session;
            // Verify a bounded amount even when compressed data expands slightly.
            if (encodedSize <= 0 || encodedSize > originalSize + Math.max(CHUNK, originalSize / 10L))
                throw new IOException("Invalid encoded length");
            this.limit = encodedSize;
        }

        private boolean loadChunk() throws IOException {
            if (ended) return false;
            if (buffer.available() != 0) return true;
            int size = in.readInt();
            if (size == 0) {
                if (processed != limit || in.read() != -1) throw new IOException("Invalid container end");
                ended = true;
                return false;
            }
            if (size < 0 || size > CHUNK || lastChunk || processed + size > limit)
                throw new IOException("Invalid chunk length");
            lastChunk = size < CHUNK;
            processed += size;
            String payload = readPart(IV) + ":" + readPart(TAG) + ":" + readPart(size);
            byte[] plain = session.decrypt(payload);
            if (plain.length != size) throw new IOException("Invalid decrypted chunk length");
            buffer = new ByteArrayInputStream(plain);
            return true;
        }

        private String readPart(int size) throws IOException {
            byte[] data = new byte[size];
            in.readFully(data);
            return Base64.getEncoder().encodeToString(data);
        }

        @Override
        public int read() throws IOException {
            return loadChunk() ? buffer.read() : -1;
        }

        @Override
        public int read(byte[] data, int offset, int length) throws IOException {
            java.util.Objects.checkFromIndexSize(offset, length, data.length);
            if (length == 0) return 0;
            return loadChunk() ? buffer.read(data, offset, length) : -1;
        }
    }
}
