package com.frankies.bootcamp.model;

/** What the server needs to invite a known user: the address to write to and the athlete they are (if linked). */
public record UserContact(String email, String athleteId) {
}
