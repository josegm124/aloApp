package com.cead.creativedirection.lambda;

import com.cead.creativedirection.application.GetCreativeFrameworkCommand;
import com.cead.creativedirection.domain.AssetType;
import com.cead.creativedirection.domain.Channel;
import com.cead.creativedirection.domain.Sector;
import com.cead.creativedirection.domain.UserExplicitChoices;

record GetCreativeFrameworkLambdaRequest(
        Sector sector, Channel channel, AssetType assetType, UserExplicitChoices userExplicitChoices, String contentIntent) {

    GetCreativeFrameworkCommand toCommand() {
        return new GetCreativeFrameworkCommand(sector, channel, assetType, userExplicitChoices, contentIntent);
    }
}
