package com.example.securefile.secgear;

import java.io.IOException;

public interface ChunkSession extends AutoCloseable {
    int CHUNK_SIZE = 65536;

    String encrypt(byte[] plaintext) throws IOException;

    byte[] decrypt(String payload) throws IOException;

    default void finish() throws IOException {}

    @Override
    default void close() {}
}
