package io.github.alokjaiswal075.ridegrid.web.security;

/**
 * The roles a RideGrid user can have. The token's {@code role} claim holds the name, and Spring Security sees it as
 * the authority {@code ROLE_<name>}, so {@code @PreAuthorize("hasRole('DRIVER')")} works as expected.
 */
public enum Role {
    RIDER,
    DRIVER,
    ADMIN;

    public String authority() {
        return "ROLE_" + name();
    }
}
