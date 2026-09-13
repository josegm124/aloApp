package com.cead.prospect.lambda;

import com.cead.prospect.application.lusha.saas.LushaRevealResult;
import java.util.List;

public record LushaRevealLambdaData(int contactsRevealed, List<RevealedContact> contacts) {

    public record RevealedContact(
            String contactId, String firstName, String lastName, String fullName, String email, String phone, String errorCode) {}

    public static LushaRevealLambdaData from(LushaRevealResult result) {
        List<RevealedContact> contacts =
                result.prospects().stream()
                        .map(
                                p ->
                                        new RevealedContact(
                                                p.lushaContactId(), p.firstName(), p.lastName(), p.fullName(), p.email(), p.phone(), p.errorCode()))
                        .toList();
        return new LushaRevealLambdaData(contacts.size(), contacts);
    }
}
