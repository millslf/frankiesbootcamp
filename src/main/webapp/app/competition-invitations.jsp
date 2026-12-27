<%@ page contentType="text/html; charset=UTF-8" pageEncoding="UTF-8" %>
<%@ page import="com.frankies.bootcamp.model.CompetitionInvitationPageView" %>
<%@ page import="com.frankies.bootcamp.model.CompetitionInvitationView" %>
<%@ page import="com.frankies.bootcamp.model.CompetitionInviteCandidateView" %>
<%@ page import="com.frankies.bootcamp.model.PastParticipantView" %>
<%@ page import="com.frankies.bootcamp.model.BootcampAthlete" %>
<%@ page import="java.util.List" %>
<%
    CompetitionInvitationPageView view = (CompetitionInvitationPageView) request.getAttribute("invitationAdminView");
    String feedback = (String) request.getAttribute("invitationAdminFeedback");
    String error = (String) request.getAttribute("invitationAdminError");
    String pageContextPath = request.getContextPath();
    String inviteMessage = request.getParameter("message");
%>
<%!
    private String escapeHtml(String value) {
        if (value == null) {
            return "";
        }
        return value
                .replace("&", "&amp;")
                .replace("<", "&lt;")
                .replace(">", "&gt;")
                .replace("\"", "&quot;")
                .replace("'", "&#39;");
    }

    private String maskEmail(String email) {
        if (email == null || email.isBlank()) {
            return "";
        }
        if (email.length() <= 5) {
            return email;
        }
        int at = email.indexOf('@');
        if (at <= 0) {
            return email;
        }
        String localPart = email.substring(0, at);
        String domain = email.substring(at);
        if (localPart.length() <= 2) {
            return localPart.substring(0, 1) + "***" + domain;
        }
        return localPart.substring(0, 1) + "***" + localPart.substring(localPart.length() - 1) + domain;
    }

    private String formatLocation(String city, String state, String country) {
        StringBuilder builder = new StringBuilder();
        if (city != null && !city.isBlank()) {
            builder.append(city.trim());
        }
        if (state != null && !state.isBlank()) {
            if (builder.length() > 0) {
                builder.append(", ");
            }
            builder.append(state.trim());
        }
        if (country != null && !country.isBlank()) {
            if (builder.length() > 0) {
                builder.append(", ");
            }
            builder.append(country.trim());
        }
        return builder.toString();
    }

    private String formatInvitedName(CompetitionInvitationView invitation) {
        if (invitation == null) {
            return "";
        }
        String firstName = invitation.getInvitedFirstname() == null ? "" : invitation.getInvitedFirstname().trim();
        String lastName = invitation.getInvitedLastname() == null ? "" : invitation.getInvitedLastname().trim();
        String fullName = (firstName + " " + lastName).trim();
        if (!fullName.isBlank()) {
            return fullName;
        }
        String displayName = invitation.getInvitedDisplayName() == null ? "" : invitation.getInvitedDisplayName().trim();
        if (!displayName.isBlank()) {
            return displayName;
        }
        return "Invited user";
    }

    private String iconOnlyRewriteButtonClass() {
        return "btn btn-light btn-sm border shadow-sm position-absolute bottom-0 end-0 me-2 mb-2 rounded-circle d-inline-flex align-items-center justify-content-center invite-rewrite-button";
    }
%>
<!DOCTYPE html>
<html lang="en">
<head>
    <meta charset="UTF-8">
    <meta name="viewport" content="width=device-width, initial-scale=1">
    <%@ include file="/WEB-INF/jspf/head-common.jspf" %>
    <title>Manage invitations</title>
    <style>
        .invite-message-wrap {
            position: relative;
        }

        .invite-message-wrap .form-control {
            padding-right: 3rem;
            padding-bottom: 3rem;
        }

        .invite-rewrite-button {
            width: 2rem;
            height: 2rem;
            padding: 0;
            opacity: 0.75;
        }

        .invite-rewrite-button:hover {
            opacity: 1;
        }
        .past-participants { max-height: 60vh; overflow-y: auto; }
        .min-w-0 { min-width: 0; }
        .email-chips { display: flex; flex-wrap: wrap; align-items: center; gap: .35rem; min-height: 3rem; cursor: text; }
        .email-chips:focus-within { border-color: #86b7fe; box-shadow: 0 0 0 .25rem rgba(13, 110, 253, .25); }
        .email-chips-input { flex: 1 1 12rem; min-width: 8rem; border: 0; outline: 0; padding: .2rem 0; background: transparent; }
        .email-chip { display: inline-flex; align-items: center; gap: .4rem; max-width: 100%; padding: .2rem .35rem .2rem .7rem; border-radius: 999px; background: #e7f1ff; color: #0a3c8a; border: 1px solid #b6d4fe; font-size: .9rem; }
        .email-chip span { overflow: hidden; text-overflow: ellipsis; white-space: nowrap; }
        .email-chip button { border: 0; background: rgba(10, 60, 138, .12); color: inherit; border-radius: 50%; width: 1.4rem; height: 1.4rem; line-height: 1; padding: 0; flex-shrink: 0; }
        .email-chip button:hover { background: rgba(10, 60, 138, .25); }
    </style>
</head>
<body class="bg-light">
<%@ include file="/WEB-INF/jspf/header.jspf" %>

<div class="container py-4">
    <div class="row justify-content-center">
        <div class="col-lg-10">
            <div class="card shadow-sm border-0 mb-4">
                <div class="card-body p-4">
                    <h1 class="h4 mb-3">Add participants to <%= escapeHtml(view == null ? "competition" : view.getCompetitionName()) %></h1>
                    <% if (feedback != null && !feedback.isBlank()) { %>
                    <div class="alert alert-success" role="alert"><%= escapeHtml(feedback) %></div>
                    <% } %>
                    <% if (error != null && !error.isBlank()) { %>
                    <div class="alert alert-danger" role="alert"><%= escapeHtml(error) %></div>
                    <% } %>

                    <h2 class="h5 mb-1">Find people</h2>
                    <p class="text-muted small mb-2">Pick from people you have competed with, or type 3 letters to search everyone on Frankies Bootcamp. They get an invitation and can accept or decline.</p>
                    <form class="mb-3" method="get" action="<%=pageContextPath%>/app/competition-invitations" data-candidate-search>
                        <input type="hidden" name="competitionId" value="<%= view == null ? "" : view.getCompetitionId() %>">
                        <div class="input-group input-group-lg">
                            <span class="input-group-text"><i class="bi bi-search"></i></span>
                            <input class="form-control" name="q" type="search" autocomplete="off" value="<%= escapeHtml(view == null || view.getSearchQuery() == null ? "" : view.getSearchQuery()) %>" placeholder="Search by name" aria-label="Search by name">
                        </div>
                    </form>

                    <details class="mb-3"<%= inviteMessage != null && !inviteMessage.isBlank() ? " open" : "" %>>
                        <summary class="small text-primary" style="cursor:pointer">Add a personal note to the invitations (optional)</summary>
                        <div class="invite-message-wrap mt-2">
                            <textarea class="form-control" id="message" name="message" form="bulkInviteForm" rows="3" placeholder="Add a friendly note for the invite email"><%= inviteMessage == null ? "" : escapeHtml(inviteMessage) %></textarea>
                            <button class="<%= iconOnlyRewriteButtonClass() %>" type="button" id="rewriteInviteMessageBtn" aria-label="AI rewrite invite message" title="AI rewrite invite message">
                                <i class="bi bi-magic"></i>
                            </button>
                        </div>
                        <div class="form-text">Keep your voice; AI can polish it or draft one from the bootcamp motto.</div>
                    </details>

                    <% List<PastParticipantView> pastParticipants = view == null ? java.util.Collections.<PastParticipantView>emptyList() : view.getPastParticipants(); %>
                    <% if (!pastParticipants.isEmpty()) { %>
                    <h2 class="h5 mb-2">Past participants <span class="text-muted fw-normal small" data-past-count>(<%= pastParticipants.size() %>)</span></h2>
                    <div class="list-group past-participants mb-2" data-past-list>
                        <% for (PastParticipantView person : pastParticipants) { %>
                        <div class="list-group-item d-flex align-items-center justify-content-between gap-2" data-past-row data-user-id="<%= escapeHtml(person.userId()) %>" data-search="<%= escapeHtml((person.displayName() + " " + person.location()).toLowerCase()) %>">
                            <div class="d-flex align-items-center gap-2 min-w-0">
                                <% if (person.profileMedium() != null && !person.profileMedium().isBlank()) { %>
                                <img class="user-avatar" src="<%= escapeHtml(person.profileMedium()) %>" alt="">
                                <span class="user-avatar-placeholder d-none"><i class="bi bi-person"></i></span>
                                <% } else { %>
                                <span class="user-avatar-placeholder"><i class="bi bi-person"></i></span>
                                <% } %>
                                <div class="min-w-0">
                                    <div class="fw-semibold text-truncate"><%= escapeHtml(person.displayName()) %></div>
                                    <% if (!person.location().isBlank()) { %>
                                    <div class="text-muted small text-truncate"><%= escapeHtml(person.location()) %></div>
                                    <% } %>
                                    <% if (person.lastCompetitionName() != null && !person.lastCompetitionName().isBlank()) { %>
                                    <div class="text-muted small text-truncate">Last: <%= escapeHtml(person.lastCompetitionName()) %></div>
                                    <% } %>
                                </div>
                            </div>
                            <div class="d-flex align-items-center gap-1 flex-shrink-0">
                                <form method="post" action="<%=pageContextPath%>/app/competition-invitations" data-invite-form="candidate" class="m-0">
                                    <input type="hidden" name="action" value="inviteCandidate">
                                    <input type="hidden" name="competitionId" value="<%= view.getCompetitionId() %>">
                                    <input type="hidden" name="invitedUserId" value="<%= escapeHtml(person.userId()) %>">
                                    <input type="hidden" name="message" value="">
                                    <button class="btn btn-sm btn-primary" type="submit">Invite</button>
                                </form>
                                <form method="post" action="<%=pageContextPath%>/app/competition-invitations" data-hide-form class="m-0">
                                    <input type="hidden" name="action" value="hidePastParticipant">
                                    <input type="hidden" name="competitionId" value="<%= view.getCompetitionId() %>">
                                    <input type="hidden" name="userId" value="<%= escapeHtml(person.userId()) %>">
                                    <button class="btn btn-sm btn-link text-secondary px-1" type="submit" title="Hide from my list" aria-label="Hide <%= escapeHtml(person.displayName()) %> from my list"><i class="bi bi-x-lg"></i></button>
                                </form>
                            </div>
                        </div>
                        <% } %>
                    </div>
                    <div class="text-muted small mb-3 d-none" data-past-empty>No past participants match. Anyone else on Frankies Bootcamp shows up below; not there? <a href="#inviteByEmail">Invite them by email</a>.</div>
                    <div class="text-success small mb-2 d-none" data-hidden-note role="status">Hidden from your list. You can bring them back under "Hidden" the next time you open this page.</div>
                    <% } %>
                    <% List<PastParticipantView> hiddenPast = view == null ? java.util.Collections.<PastParticipantView>emptyList() : view.getHiddenPastParticipants(); %>
                    <% if (!hiddenPast.isEmpty()) { %>
                    <details class="mb-3" data-hidden-list>
                        <summary class="small text-secondary" style="cursor:pointer">Hidden from your list (<%= hiddenPast.size() %>)</summary>
                        <ul class="list-group mt-2">
                            <% for (PastParticipantView person : hiddenPast) { %>
                            <li class="list-group-item d-flex align-items-center justify-content-between gap-2">
                                <span class="text-truncate"><%= escapeHtml(person.displayName()) %><% if (!person.location().isBlank()) { %> <span class="text-muted small">&middot; <%= escapeHtml(person.location()) %></span><% } %></span>
                                <form method="post" action="<%=pageContextPath%>/app/competition-invitations" class="m-0 flex-shrink-0">
                                    <input type="hidden" name="action" value="restorePastParticipant">
                                    <input type="hidden" name="competitionId" value="<%= view.getCompetitionId() %>">
                                    <input type="hidden" name="userId" value="<%= escapeHtml(person.userId()) %>">
                                    <button class="btn btn-sm btn-outline-secondary" type="submit">Restore</button>
                                </form>
                            </li>
                            <% } %>
                        </ul>
                    </details>
                    <% } %>

                    <div data-candidate-results aria-live="polite">
                    <% if (view != null && view.getCandidates() != null && !view.getCandidates().isEmpty()) { %>
                    <h2 class="h5 mb-2 mt-3">Everyone on Frankies Bootcamp</h2>
                    <div class="list-group">
                        <% for (CompetitionInviteCandidateView candidate : view.getCandidates()) { %>
                        <div class="list-group-item" data-user-id="<%= escapeHtml(candidate.getUserId()) %>">
                            <div class="d-flex justify-content-between align-items-start gap-3 flex-wrap">
                                <div>
                                    <div class="d-flex align-items-center gap-2">
                                        <% if (candidate.getProfileMedium() != null && !candidate.getProfileMedium().isBlank()) { %>
                                        <img class="user-avatar" src="<%= escapeHtml(candidate.getProfileMedium()) %>" alt="">
                                        <span class="user-avatar-placeholder d-none"><i class="bi bi-person"></i></span>
                                        <% } else { %>
                                        <span class="user-avatar-placeholder"><i class="bi bi-person"></i></span>
                                        <% } %>
                                        <div class="fw-semibold"><%= escapeHtml(candidate.getDisplayName()) %></div>
                                    </div>
                                    <% String candidateLocation = formatLocation(candidate.getCity(), candidate.getState(), candidate.getCountry()); %>
                                    <% if (!candidateLocation.isBlank()) { %>
                                    <div class="text-muted small"><%= escapeHtml(candidateLocation) %></div>
                                    <% } %>
                                </div>
                                <% if (candidate.isAlreadyInCompetition()) { %>
                                <span class="badge text-bg-secondary">Already active</span>
                                <% } else { %>
                                <form method="post" action="<%=pageContextPath%>/app/competition-invitations" data-invite-form="candidate">
                                    <input type="hidden" name="action" value="inviteCandidate">
                                    <input type="hidden" name="competitionId" value="<%= view.getCompetitionId() %>">
                                    <input type="hidden" name="invitedUserId" value="<%= escapeHtml(candidate.getUserId()) %>">
                                    <input type="hidden" name="message" value="">
                                    <button class="btn btn-sm btn-primary" type="submit">Invite</button>
                                </form>
                                <% } %>
                            </div>
                        </div>
                        <% } %>
                    </div>
                    <% } else { %>
                    <% String typedQuery = view == null || view.getSearchQuery() == null ? "" : view.getSearchQuery().trim(); %>
                    <% if (!typedQuery.isEmpty()) { %>
                    <% if (typedQuery.length() < 3) { %>
                    <div class="text-muted small mt-3">Keep typing: at least 3 letters to search everyone.</div>
                    <% } else { %>
                    <div class="text-muted small mt-3">No one found with that name. Not on Frankies Bootcamp yet? <a href="#inviteByEmail">Invite them by email instead</a>.</div>
                    <% } %>
                    <% } %>
                    <% } %>
                    </div>
                </div>
            </div>

            <div class="card shadow-sm border-0 mb-4" id="inviteByEmail">
                <div class="card-body p-4">
                    <h2 class="h5 mb-1">Invite someone who is not on Frankies Bootcamp yet</h2>
                    <p class="text-muted small mb-3">Type their email address and they get an invitation to sign up and join.</p>
                    <form method="post" id="bulkInviteForm" action="<%=pageContextPath%>/app/competition-invitations">
                        <input type="hidden" name="action" value="bulkInvite">
                        <input type="hidden" name="competitionId" value="<%= view == null ? "" : view.getCompetitionId() %>">
                        <div class="mb-3">
                            <label class="form-label" for="emails">Email addresses</label>
                            <textarea class="form-control" id="emails" name="emails" rows="3" placeholder="comma, newline, or semicolon separated emails"></textarea>
                            <div class="form-control email-chips d-none" data-email-chips>
                                <input class="email-chips-input" type="text" inputmode="email" autocomplete="off" autocapitalize="off" spellcheck="false" placeholder="Type or paste an email address" aria-label="Email address">
                            </div>
                            <div class="form-text text-danger d-none" data-email-chips-error role="alert"></div>
                            <div class="form-text d-none" data-email-chips-help>Press Enter, comma or space after each address. Tap the x to remove one.</div>
                        </div>
                        <button class="btn btn-primary" type="submit">Send invitations</button>
                    </form>
                </div>
            </div>

            <div class="card shadow-sm border-0">
                <div class="card-body p-4">
                    <h2 class="h5 mb-3">Accepted members</h2>
                    <% if (view == null || view.getAcceptedAthletes() == null || view.getAcceptedAthletes().isEmpty()) { %>
                    <div class="alert alert-info mb-4">No one has joined this competition yet.</div>
                    <% } else { %>
                    <div class="list-group mb-4">
                        <% for (BootcampAthlete accepted : view.getAcceptedAthletes()) { %>
                        <div class="list-group-item">
                            <div class="d-flex align-items-center gap-2">
                                <% if (accepted.getProfileMedium() != null && !accepted.getProfileMedium().isBlank()) { %>
                                <img class="user-avatar" src="<%= escapeHtml(accepted.getProfileMedium()) %>" alt="">
                                <span class="user-avatar-placeholder d-none"><i class="bi bi-person"></i></span>
                                <% } else { %>
                                <span class="user-avatar-placeholder"><i class="bi bi-person"></i></span>
                                <% } %>
                                <div class="fw-semibold"><%= escapeHtml((accepted.getFirstname() == null ? "" : accepted.getFirstname()) + " " + (accepted.getLastname() == null ? "" : accepted.getLastname())) %></div>
                            </div>
                            <div class="text-muted small"><%= escapeHtml(maskEmail(accepted.getEmail())) %></div>
                            <% String location = formatLocation(accepted.getCity(), accepted.getState(), accepted.getCountry()); %>
                            <% if (!location.isBlank()) { %>
                            <div class="text-muted small"><%= escapeHtml(location) %></div>
                            <% } %>
                        </div>
                        <% } %>
                    </div>
                    <% } %>

                    <h2 class="h5 mb-3">Pending invitations</h2>
                    <% if (view == null || view.getPendingInvitations() == null || view.getPendingInvitations().isEmpty()) { %>
                    <div class="alert alert-info mb-0">No pending invitations.</div>
                    <% } else { %>
                    <div class="list-group">
                        <% for (CompetitionInvitationView invitation : view.getPendingInvitations()) { %>
                        <div class="list-group-item">
                            <div class="d-flex justify-content-between align-items-start gap-3 flex-wrap">
                                <div>
                                    <div class="fw-semibold">
                                        <% if (invitation.getInvitedUserId() != null && !invitation.getInvitedUserId().isBlank()) { %>
                                        <%= escapeHtml(formatInvitedName(invitation)) %>
                                        <% } else { %>
                                        <%= escapeHtml(invitation.getInvitedEmail()) %>
                                        <% } %>
                                    </div>
                                    <div class="text-muted small">Status: <%= escapeHtml(invitation.getStatus()) %></div>
                                </div>
                                <form method="post" action="<%=pageContextPath%>/app/competition-invitations" data-confirm="Remove this pending invitation?">
                                    <input type="hidden" name="action" value="revokeInvite">
                                    <input type="hidden" name="competitionId" value="<%= view.getCompetitionId() %>">
                                    <input type="hidden" name="invitationId" value="<%= invitation.getId() %>">
                                    <button class="btn btn-outline-danger btn-sm" type="submit">Remove</button>
                                </form>
                            </div>
                        </div>
                        <% } %>
                    </div>
                    <% } %>
                </div>
            </div>
        </div>
    </div>
</div>

<div class="modal fade" id="rewriteInviteMessageModal" tabindex="-1" aria-labelledby="rewriteInviteMessageModalLabel" aria-hidden="true">
    <div class="modal-dialog modal-lg modal-dialog-scrollable">
        <div class="modal-content">
            <div class="modal-header">
                <h5 class="modal-title" id="rewriteInviteMessageModalLabel">AI rewrite invite message</h5>
                <button type="button" class="btn-close" data-bs-dismiss="modal" aria-label="Close"></button>
            </div>
            <div class="modal-body">
                <p class="text-muted small mb-3" id="rewriteInviteMessageHint">Refine what you wrote, or generate a fresh invite from the Frankies Bootcamp motto.</p>
                <div class="alert alert-info d-none" id="rewriteInviteMessageStatus"></div>
                <textarea class="form-control mb-3" id="rewriteInviteMessageSuggestion" rows="5"></textarea>
            </div>
            <div class="modal-footer">
                <button type="button" class="btn btn-outline-secondary" id="rewriteInviteMessageRegenerateBtn">Regenerate</button>
                <button type="button" class="btn btn-primary" id="rewriteInviteMessageUseBtn">Use this text</button>
            </div>
        </div>
    </div>
</div>
<script nonce="<%= com.frankies.bootcamp.filter.CspFilter.nonce(request) %>">
    (function () {
        function initRewriteInviteMessage() {
        const messageField = document.getElementById('message');
        const rewriteButton = document.getElementById('rewriteInviteMessageBtn');
        const modalElement = document.getElementById('rewriteInviteMessageModal');
        const modalHint = document.getElementById('rewriteInviteMessageHint');
        const modalStatus = document.getElementById('rewriteInviteMessageStatus');
        const suggestionField = document.getElementById('rewriteInviteMessageSuggestion');
        const useButton = document.getElementById('rewriteInviteMessageUseBtn');
        const regenerateButton = document.getElementById('rewriteInviteMessageRegenerateBtn');
        if (!messageField || !rewriteButton || !modalElement || !suggestionField || !useButton || !regenerateButton) {
            return;
        }
        if (!window.bootstrap || !bootstrap.Modal) {
            return;
        }
        const modal = bootstrap.Modal.getOrCreateInstance(modalElement);
        let sourceMessage = '';

        function setStatus(text, isError) {
            if (!modalStatus) {
                return;
            }
            modalStatus.textContent = text || '';
            modalStatus.classList.toggle('d-none', !text);
            modalStatus.classList.toggle('alert-danger', !!isError);
            modalStatus.classList.toggle('alert-info', !isError);
        }

        function loadRewriteSuggestion() {
            const params = new URLSearchParams();
            params.set('action', 'rewriteMessage');
            params.set('competitionId', '<%= view == null ? "" : view.getCompetitionId() %>');
            params.set('message', sourceMessage);
            setStatus('Thinking…', false);
            suggestionField.value = '';
            fetch('<%=pageContextPath%>/app/competition-invitations?' + params.toString(), {
                credentials: 'include',
                cache: 'no-store',
                headers: { 'Accept': 'application/json' }
            })
                .then(function (response) {
                    if (!response.ok) {
                        throw new Error('Could not rewrite invite message right now.');
                    }
                    return response.json();
                })
                .then(function (data) {
                    suggestionField.value = data && data.message ? data.message : '';
                    setStatus(data && data.source === 'generated' ? 'Fresh invite generated from the bootcamp motto.' : 'Invite polished while keeping your message.', false);
                })
                .catch(function () {
                    suggestionField.value = sourceMessage;
                    setStatus('Could not rewrite the message right now.', true);
                });
        }

        rewriteButton.addEventListener('click', function () {
            sourceMessage = messageField.value || '';
            if (modalHint) {
                modalHint.textContent = sourceMessage.trim()
                    ? 'AI will keep your meaning and voice, then polish the invite.'
                    : 'AI will draft a fresh invite from the Frankies Bootcamp motto.';
            }
            loadRewriteSuggestion();
            modal.show();
        });

        regenerateButton.addEventListener('click', function () {
            loadRewriteSuggestion();
        });

        useButton.addEventListener('click', function () {
            messageField.value = suggestionField.value || sourceMessage;
            messageField.dispatchEvent(new Event('input', { bubbles: true }));
            modal.hide();
        });

        document.addEventListener('submit', function (event) {
            const form = event.target;
            if (!form || !form.matches || !form.matches('form[data-invite-form="candidate"]')) { return; }
            const hiddenMessage = form.querySelector('input[name="message"]');
            if (hiddenMessage) {
                hiddenMessage.value = messageField.value;
            }
        }, true);
        }

        // Search as you type, but only from 3 letters, so one letter does not list half the site.
        (function liveSearch() {
            const searchForm = document.querySelector('form[data-candidate-search]');
            const results = document.querySelector('[data-candidate-results]');
            if (!searchForm || !results || !window.fetch || !window.DOMParser) { return; }
            const input = searchForm.querySelector('input[name="q"]');
            const MIN_LETTERS = 3;
            let timer = null;
            let latest = 0;
            function showHint(text) {
                const hint = document.createElement('div');
                hint.className = 'alert alert-info mb-0';
                hint.textContent = text;
                results.replaceChildren(hint);
            }
            function search() {
                const query = input.value.trim();
                if (query.length < MIN_LETTERS) {
                    latest++;
                    showHint(query.length === 0 ? 'Type at least ' + MIN_LETTERS + ' letters of a name to search.' : 'Keep typing: at least ' + MIN_LETTERS + ' letters.');
                    return;
                }
                const ticket = ++latest;
                const params = new URLSearchParams(new FormData(searchForm));
                fetch(searchForm.getAttribute('action') + '?' + params.toString(), { credentials: 'include', loadingOverlay: false, headers: { 'X-Requested-With': 'fetch' } })
                    .then(function (response) { return response.text(); })
                    .then(function (html) {
                        if (ticket !== latest) { return; }      // a newer search is already on its way
                        const fresh = new DOMParser().parseFromString(html, 'text/html').querySelector('[data-candidate-results]');
                        if (fresh) { results.replaceChildren.apply(results, Array.from(fresh.childNodes)); }
                    })
                    .catch(function () { if (ticket === latest) { showHint('The search did not work. Try again.'); } });
            }
            input.addEventListener('input', function () {
                window.clearTimeout(timer);
                timer = window.setTimeout(search, 300);
            });
            searchForm.addEventListener('submit', function (event) {
                event.preventDefault();
                window.clearTimeout(timer);
                search();
            });
        })();

        // Past participants: filter them as you type, hide them from the site-wide results below, and invite without a page reload.
        (function pastParticipantsAndInvites() {
            const searchInput = document.querySelector('form[data-candidate-search] input[name="q"]');
            const pastList = document.querySelector('[data-past-list]');
            const pastEmpty = document.querySelector('[data-past-empty]');
            const results = document.querySelector('[data-candidate-results]');
            const messageField = document.getElementById('message');

            function filterPast() {
                if (!pastList || !searchInput) { return; }
                const term = searchInput.value.trim().toLowerCase();
                let shown = 0;
                pastList.querySelectorAll('[data-past-row]').forEach(function (row) {
                    const match = !term || (row.getAttribute('data-search') || '').indexOf(term) !== -1;
                    row.classList.toggle('d-none', !match);
                    if (match) { shown++; }
                });
                if (pastEmpty) { pastEmpty.classList.toggle('d-none', shown > 0); }
            }

            // Someone already in the past list is not shown a second time in the site-wide results.
            function hidePastInResults() {
                if (!pastList || !results) { return; }
                const ids = new Set(Array.from(pastList.querySelectorAll('[data-past-row]')).map(function (row) { return row.getAttribute('data-user-id'); }));
                results.querySelectorAll('.list-group-item[data-user-id]').forEach(function (item) {
                    item.classList.toggle('d-none', ids.has(item.getAttribute('data-user-id')));
                });
            }

            if (searchInput) { searchInput.addEventListener('input', filterPast); }
            if (results && window.MutationObserver) { new MutationObserver(hidePastInResults).observe(results, { childList: true }); }
            filterPast();
            hidePastInResults();

            // The small x: take the person off this admin's own list (nothing changes for them), without a page reload.
            document.addEventListener('submit', function (event) {
                const form = event.target;
                if (!form || !form.matches || !form.matches('form[data-hide-form]') || !window.fetch) { return; }
                event.preventDefault();
                const row = form.closest('[data-past-row]');
                const button = form.querySelector('button[type="submit"]');
                if (button) { button.disabled = true; }
                fetch(form.getAttribute('action'), {
                    method: 'POST',
                    credentials: 'include',
                    loadingOverlay: false,
                    headers: { 'X-Requested-With': 'fetch', 'Accept': 'application/json' },
                    body: new URLSearchParams(new FormData(form))
                })
                    .then(function (response) { return response.json(); })
                    .then(function (data) {
                        if (!data || !data.ok) { throw new Error('failed'); }
                        if (row) { row.remove(); }
                        const left = pastList ? pastList.querySelectorAll('[data-past-row]').length : 0;
                        const count = document.querySelector('[data-past-count]');
                        if (count) { count.textContent = '(' + left + ')'; }
                        const note = document.querySelector('[data-hidden-note]');
                        if (note) { note.classList.remove('d-none'); }
                        filterPast();
                    })
                    .catch(function () { if (button) { button.disabled = false; } });
            });

            document.addEventListener('submit', function (event) {
                const form = event.target;
                if (!form || !form.matches || !form.matches('form[data-invite-form="candidate"]') || !window.fetch) { return; }
                event.preventDefault();
                const hiddenMessage = form.querySelector('input[name="message"]');
                if (hiddenMessage && messageField) { hiddenMessage.value = messageField.value; }
                const button = form.querySelector('button[type="submit"]');
                const note = form.parentNode.querySelector('.invite-error') || document.createElement('div');
                note.className = 'invite-error text-danger small mt-1';
                note.textContent = '';
                if (button) { button.disabled = true; button.textContent = 'Inviting…'; }
                fetch(form.getAttribute('action'), {
                    method: 'POST',
                    credentials: 'include',
                    loadingOverlay: false,
                    headers: { 'X-Requested-With': 'fetch', 'Accept': 'application/json' },
                    body: new URLSearchParams(new FormData(form))
                })
                    .then(function (response) { return response.json(); })
                    .then(function (data) {
                        if (data && data.ok) {
                            const done = document.createElement('span');
                            done.className = 'badge text-bg-success';
                            done.textContent = 'Invited ✓';
                            form.replaceWith(done);
                        } else {
                            throw new Error(data && data.message ? data.message : 'Could not send the invitation.');
                        }
                    })
                    .catch(function (error) {
                        if (button) { button.disabled = false; button.textContent = 'Invite'; }
                        note.textContent = error && error.message ? error.message : 'Could not send the invitation.';
                        form.after(note);
                    });
            });
        })();

        if (document.readyState === 'loading') {
            document.addEventListener('DOMContentLoaded', initRewriteInviteMessage);
        } else {
            initRewriteInviteMessage();
        }
    })();

    // Email addresses as removable bubbles. The plain textarea stays as the real form field (and the fallback without JavaScript).
    (function emailChips() {
        const box = document.querySelector('[data-email-chips]');
        const textarea = document.getElementById('emails');
        if (!box || !textarea) { return; }
        const form = textarea.form;
        const input = box.querySelector('input');
        const errorBox = document.querySelector('[data-email-chips-error]');
        const help = document.querySelector('[data-email-chips-help]');
        const valid = /^[^\s@,;]+@[^\s@,;]+\.[^\s@,;]{2,}$/;
        const emails = [];

        textarea.classList.add('d-none');
        box.classList.remove('d-none');
        help.classList.remove('d-none');

        function showError(text) {
            errorBox.textContent = text || '';
            errorBox.classList.toggle('d-none', !text);
        }
        function sync() {
            textarea.value = emails.join(', ');
        }
        function addChip(email) {
            if (emails.some((e) => e.toLowerCase() === email.toLowerCase())) { return; }
            emails.push(email);
            const chip = document.createElement('span');
            chip.className = 'email-chip';
            chip.dataset.email = email;
            const label = document.createElement('span');
            label.textContent = email;
            const remove = document.createElement('button');
            remove.type = 'button';
            remove.setAttribute('aria-label', 'Remove ' + email);
            remove.textContent = '×';
            remove.addEventListener('click', function () {
                const at = emails.indexOf(email);
                if (at >= 0) { emails.splice(at, 1); }
                chip.remove();
                sync();
                input.focus();
            });
            chip.append(label, remove);
            box.insertBefore(chip, input);
            sync();
        }
        // Turns what is typed or pasted into bubbles; anything that is not an email stays in the box so it can be fixed.
        function commit() {
            const tokens = input.value.split(/[\s,;]+/).filter(Boolean);
            if (tokens.length === 0) { input.value = ''; showError(''); return true; }
            const bad = [];
            tokens.forEach((token) => {
                // Accept pasted mail links too: mailto:name@example.com?subject=... becomes name@example.com
                const clean = token.replace(/^<|>$/g, '').replace(/^mailto:/i, '').replace(/\?.*$/, '').replace(/^<|>$/g, '');
                if (valid.test(clean)) { addChip(clean); } else { bad.push(token); }
            });
            input.value = bad.join(' ');
            showError(bad.length > 0 ? '"' + bad[0] + '" does not look like an email address. Fix it, or clear it.' : '');
            return bad.length === 0;
        }

        box.addEventListener('click', function () { input.focus(); });
        input.addEventListener('keydown', function (event) {
            if (event.key === 'Enter' || event.key === ',' || event.key === ';' || event.key === ' ') {
                if (input.value.trim() === '') {
                    event.preventDefault();   // Enter in this box never sends the form; use the button
                    return;
                }
                event.preventDefault();
                commit(true);
            } else if (event.key === 'Backspace' && input.value === '' && emails.length > 0) {
                const last = box.querySelectorAll('.email-chip');
                last[last.length - 1].querySelector('button').click();
            }
        });
        input.addEventListener('paste', function () { setTimeout(function () { commit(true); }, 0); });
        input.addEventListener('input', function () { if (/[\s,;]/.test(input.value)) { commit(true); } else { showError(''); } });
        input.addEventListener('blur', function () { commit(true); });
        form.addEventListener('submit', function (event) {
            const ok = commit(true);
            if (!ok) { event.preventDefault(); return; }
            if (emails.length === 0) {
                event.preventDefault();
                showError('Add at least one email address first.');
                input.focus();
            }
        });
    })();
</script>
</body>
</html>
