package com.cead.platform.domain.audit;

/** Write-only port: the reference audit trail every product Lambda writes to after each call. */
public interface AuditRepository {

    void record(AuditRecord record);
}
