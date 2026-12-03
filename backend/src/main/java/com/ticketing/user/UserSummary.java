package com.ticketing.user;

/** The public face of a user: never includes the password hash. */
public record UserSummary(Long id, String email, String fullName, Role role) {

    public static UserSummary of(User user) {
        return user == null ? null
                : new UserSummary(user.getId(), user.getEmail(), user.getFullName(), user.getRole());
    }
}
