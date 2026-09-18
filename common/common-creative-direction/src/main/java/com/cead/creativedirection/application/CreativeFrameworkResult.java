package com.cead.creativedirection.application;

import com.cead.creativedirection.domain.AssetType;
import com.cead.creativedirection.domain.Channel;
import com.cead.creativedirection.domain.Sector;
import com.cead.creativedirection.domain.UserExplicitChoices;
import java.util.List;

/**
 * Technical, agent-facing output - not written for a human reader (product spec §"Respuestas
 * exitosas"). The calling LLM reinterprets this into a creative brief before showing anything to
 * the end user.
 */
public record CreativeFrameworkResult(
        Sector sector,
        Channel channel,
        AssetType assetType,
        UserExplicitChoices userChoicesToPreserve,
        RecommendedFramework recommendedFramework,
        List<String> hardRules,
        List<String> softRecommendations,
        String requiredCapability,
        CapabilityFallback capabilityFallback) {}
