package com.cead.platform.support;

import com.cead.platform.domain.audit.AuditRecord;
import com.cead.platform.domain.audit.AuditRepository;
import java.util.ArrayList;
import java.util.List;

public class InMemoryAuditRepository implements AuditRepository {

    private final List<AuditRecord> records = new ArrayList<>();

    @Override
    public void record(AuditRecord record) {
        records.add(record);
    }

    public List<AuditRecord> records() {
        return List.copyOf(records);
    }
}
