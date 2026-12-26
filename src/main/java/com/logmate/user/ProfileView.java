package com.logmate.user;

/** What the API returns for a profile: name, headline and the profile details. */
public record ProfileView(String name, String headline, Profile profile) {

    public static ProfileView from(User u) {
        return new ProfileView(u.getName(), u.getHeadline(), u.getProfile());
    }
}
