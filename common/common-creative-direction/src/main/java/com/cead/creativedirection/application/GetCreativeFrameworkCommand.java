package com.cead.creativedirection.application;

import com.cead.creativedirection.domain.AssetType;
import com.cead.creativedirection.domain.Channel;
import com.cead.creativedirection.domain.Sector;
import com.cead.creativedirection.domain.UserExplicitChoices;

/**
 * @param sector required - which of the closed V1 sectors to draw the framework from.
 * @param channel required - which of the closed V1 channels to tailor composition/tone notes for.
 * @param assetType null defaults to {@link AssetType#STATIC_IMAGE} - the product spec's own V1 default; CAROUSEL only when the caller explicitly asks.
 */
public record GetCreativeFrameworkCommand(
        Sector sector, Channel channel, AssetType assetType, UserExplicitChoices userExplicitChoices, String contentIntent) {

    public GetCreativeFrameworkCommand {
        if (sector == null) {
            throw new IllegalArgumentException("sector is required.");
        }
        if (channel == null) {
            throw new IllegalArgumentException("channel is required.");
        }
        assetType = assetType == null ? AssetType.STATIC_IMAGE : assetType;
        userExplicitChoices = userExplicitChoices == null ? UserExplicitChoices.empty() : userExplicitChoices;
    }
}
