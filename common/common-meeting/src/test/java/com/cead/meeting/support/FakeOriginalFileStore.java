package com.cead.meeting.support;

import com.cead.meeting.application.port.OriginalFileStore;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;

public class FakeOriginalFileStore implements OriginalFileStore {

    private final ConcurrentMap<String, byte[]> filesByKey = new ConcurrentHashMap<>();
    public final java.util.List<String> deletedKeys = new java.util.concurrent.CopyOnWriteArrayList<>();

    public void put(String s3Key, byte[] content) {
        filesByKey.put(s3Key, content);
    }

    @Override
    public byte[] read(String userId, String documentId, String s3Key) {
        byte[] content = filesByKey.get(s3Key);
        if (content == null) {
            throw new IllegalStateException("No file at " + s3Key);
        }
        return content;
    }

    @Override
    public void delete(String userId, String documentId, String s3Key) {
        filesByKey.remove(s3Key);
        deletedKeys.add(s3Key);
    }
}
