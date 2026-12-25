package com.frankies.bootcamp.model;

/**
 * Someone the signed-in admin has already shared a competition with. No email address on purpose: this goes to the browser,
 * and the server looks the address up itself when the admin invites them. The area and photo are there so two people with
 * the same name can be told apart.
 */
public record PastParticipantView(
        String userId,
        String athleteId,
        String displayName,
        String profileMedium,
        String location,
        String lastCompetitionName
) {
}
