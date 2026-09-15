package com.cead.meeting.support;

import com.cead.meeting.domain.document.MeetingDocument;
import com.cead.meeting.domain.document.MeetingDocumentRepository;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;

public class InMemoryMeetingDocumentRepository implements MeetingDocumentRepository {

    private final ConcurrentMap<String, MeetingDocument> byKey = new ConcurrentHashMap<>();

    @Override
    public void save(MeetingDocument document) {
        byKey.put(key(document.userId(), document.documentId()), document);
    }

    @Override
    public Optional<MeetingDocument> findByUserIdAndDocumentId(String userId, String documentId) {
        return Optional.ofNullable(byKey.get(key(userId, documentId)));
    }

    @Override
    public List<MeetingDocument> findByUserId(String userId) {
        List<MeetingDocument> result = new ArrayList<>();
        for (MeetingDocument document : byKey.values()) {
            if (document.userId().equals(userId)) {
                result.add(document);
            }
        }
        return result;
    }

    @Override
    public void delete(String userId, String documentId) {
        byKey.remove(key(userId, documentId));
    }

    private static String key(String userId, String documentId) {
        return userId + "#" + documentId;
    }
}
