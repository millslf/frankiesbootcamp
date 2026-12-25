package com.frankies.bootcamp.model;

/** One person in one shared competition, straight from the database. The service turns these into a distinct, sorted list. */
public record PastParticipantRow(
        String userId,
        String athleteId,
        String displayName,
        String firstname,
        String lastname,
        String email,
        String profileMedium,
        String city,
        String state,
        String country,
        long competitionId,
        String competitionName,
        long competitionStart
) {
}
