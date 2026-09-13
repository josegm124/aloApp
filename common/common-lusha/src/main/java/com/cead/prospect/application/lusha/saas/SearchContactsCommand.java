package com.cead.prospect.application.lusha.saas;

import com.cead.prospect.domain.model.lusha.ProspectSearchCriteria;

public record SearchContactsCommand(ProspectSearchCriteria criteria, int page, int pageSize) {}
