package com.frankies.bootcamp.servlet;

import com.frankies.bootcamp.model.CompetitionSummaryView;
import com.frankies.bootcamp.model.OnboardingState;
import com.frankies.bootcamp.model.OnboardingStatus;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

class BootcampServletTest {

    @Test
    void defaultSelectedCompetitionUsesOnlyCurrentActiveCompetition() {
        CompetitionSummaryView active = competition(6L, "Current");
        OnboardingStatus status = status(List.of(active), List.of(competition(7L, "Past")));

        Long selectedCompetitionId = BootcampServlet.defaultSelectedCompetitionId(null, null, status);

        assertEquals(6L, selectedCompetitionId);
    }

    @Test
    void defaultSelectedCompetitionKeepsExplicitPastSelection() {
        CompetitionSummaryView active = competition(6L, "Current");
        OnboardingStatus status = status(List.of(active), List.of(competition(7L, "Past")));

        Long selectedCompetitionId = BootcampServlet.defaultSelectedCompetitionId(7L, null, status);

        assertEquals(7L, selectedCompetitionId);
    }

    @Test
    void defaultSelectedCompetitionDoesNotPickBetweenMultipleActiveCompetitions() {
        OnboardingStatus status = status(List.of(competition(6L, "Current"), competition(8L, "Second Current")), List.of());

        Long selectedCompetitionId = BootcampServlet.defaultSelectedCompetitionId(null, null, status);

        assertNull(selectedCompetitionId);
    }

    @Test
    void defaultSelectedCompetitionPrefersLastViewedCompetition() {
        CompetitionSummaryView current = competition(6L, "Current");
        CompetitionSummaryView past = competition(7L, "Past");
        OnboardingStatus status = status(List.of(current), List.of(past));

        Long selectedCompetitionId = BootcampServlet.defaultSelectedCompetitionId(null, 7L, status);

        assertEquals(7L, selectedCompetitionId);
    }

    @Test
    void invitationPagesAreReachableBeforeYouBelongToAnyCompetition() {
        assertEquals(true, BootcampServlet.isInvitationPath("/bootcamp", "/bootcamp/app/invitations"));
        assertEquals(true, BootcampServlet.isInvitationPath("/bootcamp", "/bootcamp/app/invitations/respond"));
        assertEquals(true, BootcampServlet.isInvitationPath("", "/app/competition-invitations"));
        assertEquals(false, BootcampServlet.isInvitationPath("/bootcamp", "/bootcamp/app"));
        assertEquals(false, BootcampServlet.isInvitationPath("", "/app/invitations-other"));
    }

    @Test
    void competitionManagementPathBypassesOnboardingGate() {
        assertEquals(true, BootcampServlet.isCompetitionManagementPath("/bootcamp", "/bootcamp/app/competitions"));
        assertEquals(false, BootcampServlet.isCompetitionManagementPath("/bootcamp", "/bootcamp/app"));
    }

    private static OnboardingStatus status(List<CompetitionSummaryView> activeCompetitions,
                                           List<CompetitionSummaryView> pastCompetitions) {
        return new OnboardingStatus(
                OnboardingState.READY,
                true,
                true,
                !activeCompetitions.isEmpty(),
                activeCompetitions.isEmpty() ? null : activeCompetitions.get(0),
                activeCompetitions,
                pastCompetitions
        );
    }

    private static CompetitionSummaryView competition(long id, String name) {
        return new CompetitionSummaryView(
                id,
                name,
                "Australia/Sydney",
                Instant.now().getEpochSecond(),
                null,
                "active"
        );
    }
}
