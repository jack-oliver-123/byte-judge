package com.jack.bytejudge.common.web;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/** Contest browser paths must get the same live identity revalidation as other protected routes. */
class ProtectedPathsTest {

    @Test
    void contestProtectedSubpathsRequireLiveIdentityVerification() {
        for (String path : new String[] {
                "/api/v1/contests/7/register",
                "/api/v1/contests/7/problems",
                "/api/v1/contests/7/problems/1",
                "/api/v1/contests/7/runs",
                "/api/v1/contests/7/submissions",
                "/api/v1/me/contests",
                "/api/v1/admin/contests/7/publish"}) {
            assertThat(ProtectedPaths.isProtected(path)).as(path).isTrue();
        }
    }

    @Test
    void publicContestBrowseAndStandingsRemainAccessibleToGuests() {
        for (String path : new String[] {
                "/api/v1/contests",
                "/api/v1/contests/7",
                "/api/v1/contests/7/standings"}) {
            assertThat(ProtectedPaths.isProtected(path)).as(path).isFalse();
        }
    }
}
