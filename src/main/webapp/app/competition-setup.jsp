<%@ page contentType="text/html; charset=UTF-8" pageEncoding="UTF-8" %>
<%@ page import="com.frankies.bootcamp.model.CompetitionInvitationView" %>
<%@ page import="com.frankies.bootcamp.model.CompetitionSetupView" %>
<%@ page import="com.frankies.bootcamp.model.CompetitionSummaryView" %>
<%@ page import="java.time.Instant" %>
<%@ page import="java.time.ZoneId" %>
<%@ page import="java.time.format.DateTimeFormatter" %>
<%@ page import="java.util.TreeSet" %>
<%
    CompetitionSetupView setupView = (CompetitionSetupView) request.getAttribute("competitionSetupView");
    List<CompetitionInvitationView> pendingInvitations = (List<CompetitionInvitationView>) request.getAttribute("pendingCompetitionInvitations");
    String pageContextPath = request.getContextPath();
    String error = (String) request.getAttribute("competitionSetupError");
    String generatedName = (String) request.getAttribute("competitionSetupGeneratedName");
    DateTimeFormatter formatter = DateTimeFormatter.ofPattern("dd MMM yyyy");
    TreeSet<String> availableTimezones = new TreeSet<>(ZoneId.getAvailableZoneIds());
    com.frankies.bootcamp.service.DBService.CompetitionEditDetails edit = (com.frankies.bootcamp.service.DBService.CompetitionEditDetails) request.getAttribute("competitionEdit");
    boolean editing = edit != null;
    boolean started = editing && Boolean.TRUE.equals(request.getAttribute("competitionEditStarted"));
    // Values come from the submitted form when the page is shown again after an error, otherwise from the competition being edited.
    String formName = request.getParameter("competitionName") != null ? request.getParameter("competitionName")
            : editing ? edit.name() : (generatedName == null || generatedName.isBlank() ? "Bright Sprint" : generatedName);
    String formTimezone = request.getParameter("timezone") != null ? request.getParameter("timezone") : editing ? edit.timezone() : "";
    boolean keepTimezone = editing || request.getParameter("timezone") != null;
    ZoneId formZone = ZoneId.of(formTimezone == null || formTimezone.isBlank() || !availableTimezones.contains(formTimezone) ? "UTC" : formTimezone);
    String formStart = request.getParameter("startDate") != null ? request.getParameter("startDate")
            : editing ? Instant.ofEpochSecond(edit.startTimestamp()).atZone(formZone).toLocalDate().toString() : "";
    String formEnd = request.getParameter("endDate") != null ? request.getParameter("endDate")
            : editing && edit.endTimestamp() != null ? Instant.ofEpochSecond(edit.endTimestamp()).atZone(formZone).toLocalDate().toString() : "";
    String formGoal = request.getParameter("startingGoal") != null ? request.getParameter("startingGoal")
            : editing ? (edit.adminStartingGoal() == Math.rint(edit.adminStartingGoal()) ? String.valueOf((long) edit.adminStartingGoal()) : String.valueOf(edit.adminStartingGoal()))
            : (setupView == null || setupView.getSuggestedStartingGoal() == null ? "20" : String.valueOf(setupView.getSuggestedStartingGoal()));
    java.util.Set<String> chosenSports = new java.util.HashSet<>();
    if (request.getParameterValues("eligibleSports") != null) {
        chosenSports.addAll(java.util.Arrays.asList(request.getParameterValues("eligibleSports")));
    } else if (editing && request.getParameter("action") == null) {
        java.util.Set<String> stored = com.frankies.bootcamp.sport.EligibleSports.parse(edit.eligibleSports());
        if (stored != null) { chosenSports.addAll(stored); }
    }
    boolean pickSports = !chosenSports.isEmpty();
%>
<!DOCTYPE html>
<html lang="en">
<head>
    <meta charset="UTF-8">
    <meta name="viewport" content="width=device-width, initial-scale=1">
    <%@ include file="/WEB-INF/jspf/head-common.jspf" %>
    <title>Competition setup</title>
    <style>
        .timezone-picker {
            max-width: 100%;
        }

        .timezone-select {
            width: 100%;
            min-width: 0;
            overflow: hidden;
            text-overflow: ellipsis;
            white-space: nowrap;
        }

        .submit-state {
            display: none;
        }

        .is-submitting .submit-label {
            display: none;
        }

        .is-submitting .submit-state {
            display: inline-flex;
            align-items: center;
            gap: 0.5rem;
        }
    </style>
</head>
<body class="bg-light">
<%@ include file="/WEB-INF/jspf/header.jspf" %>

<div class="container py-5">
    <div class="row justify-content-center">
        <div class="col-xl-10">
            <div class="text-center mb-4">
                <h1 class="h3 mb-2"><%= editing ? "Edit competition" : "Competition setup" %></h1>
                <p class="text-muted mb-0"><%= editing ? "Change the details until the competition starts." : "Create a competition for your group or join one that already exists." %></p>
            </div>

            <% if (error != null && !error.isBlank()) { %>
            <div class="alert alert-danger" role="alert"><%= error %></div>
            <% } %>

            <div class="row g-4">
                <div class="col-lg-7">
                    <div class="card h-100 shadow-sm border-0">
                        <div class="card-body p-4">
                            <h2 class="h5 mb-1"><%= editing ? "Edit competition" : "Create a competition" %></h2>
                            <% if (!started) { %>
                            <ol class="list-unstyled d-flex gap-2 small mb-3" aria-label="Steps">
                                <li><span class="badge bg-primary" data-step-badge="1">1 The basics</span></li>
                                <li><span class="badge bg-secondary" data-step-badge="2">2 What counts</span></li>
                            </ol>
                            <% } else { %>
                            <div class="alert alert-info small">This competition has started, so only its name can change. Dates, sports and goals are locked because they would change everyone's scores.</div>
                            <% } %>
                            <form method="post" action="<%=pageContextPath%>/app/competition-setup" data-competition-create-form>
                                <input type="hidden" name="action" value="<%= editing ? "update" : "create" %>">
                                <% if (editing) { %><input type="hidden" name="competitionId" value="<%= edit.id() %>"><% } %>

                                <div data-wizard-step="1">
                                    <div class="mb-3">
                                        <label class="form-label" for="competitionName">Competition name</label>
                                        <input class="form-control" id="competitionName" name="competitionName" required maxlength="80"
                                               value="<%= com.frankies.bootcamp.util.HtmlText.escape(formName) %>">
                                    </div>

                                    <div class="mb-3">
                                        <label class="form-label" for="timezone">Timezone</label>
                                        <% if (!started) { %><input class="form-control mb-2" id="timezoneFilter" type="search" placeholder="Filter timezones"><% } %>
                                        <select class="form-select timezone-select" id="timezone" name="timezone" required <%= started ? "disabled" : "" %> <%= keepTimezone ? "data-keep=\"true\"" : "" %>>
                                            <% for (String timezone : availableTimezones) { %>
                                            <option value="<%= timezone %>" <%= timezone.equals(formTimezone) ? "selected" : "" %>><%= timezone %></option>
                                            <% } %>
                                        </select>
                                        <% if (!started && !keepTimezone) { %><div class="form-text">Your device timezone will be selected automatically.</div><% } %>
                                    </div>

                                    <div class="row g-3 mb-3">
                                        <div class="col-sm-6">
                                            <label class="form-label" for="startDate">Start date</label>
                                            <input class="form-control" id="startDate" name="startDate" type="date" required value="<%= formStart %>" <%= started ? "disabled" : "" %>>
                                        </div>
                                        <div class="col-sm-6">
                                            <label class="form-label" for="endDate">End date <span class="text-muted small">(optional)</span></label>
                                            <input class="form-control" id="endDate" name="endDate" type="date" value="<%= formEnd %>" <%= started ? "disabled" : "" %>>
                                        </div>
                                    </div>

                                    <div class="mb-3">
                                        <label class="form-label" for="startingGoal">Your weekly goal in km</label>
                                        <input class="form-control" id="startingGoal" name="startingGoal" type="number" min="0" step="0.1" value="<%= formGoal %>" <%= started ? "disabled" : "" %>>
                                        <div class="form-text">Each person sets their own when they join.</div>
                                    </div>

                                    <% if (started) { %>
                                    <button class="btn btn-primary" type="submit">Save name</button>
                                    <a class="btn btn-link" href="<%=pageContextPath%>/app/competitions">Cancel</a>
                                    <% } else { %>
                                    <button class="btn btn-primary" type="button" data-wizard-next>Next: what counts</button>
                                    <% if (editing) { %><a class="btn btn-link" href="<%=pageContextPath%>/app/competitions">Cancel</a><% } %>
                                    <% } %>
                                </div>

                                <% if (!started) { %>
                                <div data-wizard-step="2" hidden>
                                    <fieldset class="mb-3">
                                        <legend class="h6">Which sports count?</legend>
                                        <div class="form-check">
                                            <input class="form-check-input" type="radio" name="sportsMode" id="sportsAll" value="all" data-sports-mode <%= pickSports ? "" : "checked" %>>
                                            <label class="form-check-label" for="sportsAll"><strong>Everything counts</strong> <span class="text-muted">(recommended): every Strava sport is scored, each at its own rate. <a href="<%=pageContextPath%>/scoring" target="_blank" rel="noopener">See the rates</a></span></label>
                                        </div>
                                        <div class="form-check">
                                            <input class="form-check-input" type="radio" name="sportsMode" id="sportsPick" value="pick" data-sports-mode <%= pickSports ? "checked" : "" %>>
                                            <label class="form-check-label" for="sportsPick"><strong>Only the sports I pick</strong> <span class="text-muted">: anything else is ignored in this competition.</span></label>
                                        </div>
                                    </fieldset>

                                    <div data-sports-picker <%= pickSports ? "" : "hidden" %>>
                                        <% for (java.util.Map.Entry<com.frankies.bootcamp.sport.SportRates.Category, List<com.frankies.bootcamp.sport.SportRates.Rate>> group : com.frankies.bootcamp.sport.SportRates.byCategory().entrySet()) {
                                               if (group.getValue().isEmpty()) { continue; } %>
                                        <div class="mb-3" data-sport-group>
                                            <div class="d-flex justify-content-between align-items-center border-bottom pb-1 mb-2">
                                                <strong><%= group.getKey().icon() %> <%= group.getKey().title() %></strong>
                                                <span class="small">
                                                    <button type="button" class="btn btn-link btn-sm p-0" data-group-toggle="all">All</button> |
                                                    <button type="button" class="btn btn-link btn-sm p-0" data-group-toggle="none">None</button>
                                                </span>
                                            </div>
                                            <div class="row g-1">
                                                <% for (com.frankies.bootcamp.sport.SportRates.Rate rate : group.getValue()) {
                                                       String sportId = "sport-" + rate.label().replaceAll("[^A-Za-z0-9]", ""); %>
                                                <div class="col-12 col-sm-6">
                                                    <div class="form-check">
                                                        <input class="form-check-input" type="checkbox" name="eligibleSports" id="<%= sportId %>" value="<%= com.frankies.bootcamp.util.HtmlText.escape(rate.label()) %>" data-sport-box <%= chosenSports.contains(rate.label()) ? "checked" : "" %>>
                                                        <label class="form-check-label" for="<%= sportId %>"><%= com.frankies.bootcamp.util.HtmlText.escape(rate.name()) %> <span class="text-muted small">(<%= rate.countsAsLabel() %> <%= rate.valueText() %> km)</span></label>
                                                    </div>
                                                </div>
                                                <% } %>
                                            </div>
                                        </div>
                                        <% } %>
                                    </div>
                                    <div class="text-danger small mb-2" data-sports-error hidden>Tick at least one sport, or choose "Everything counts".</div>

                                    <div class="card bg-light border-0 mb-3"><div class="card-body py-2 small" data-wizard-summary></div></div>

                                    <button class="btn btn-outline-secondary" type="button" data-wizard-back>Back</button>
                                    <button class="btn btn-primary" type="submit" data-competition-create-button>
                                        <span class="submit-label"><%= editing ? "Save changes" : "Create competition and continue to invites" %></span>
                                        <span class="submit-state" aria-hidden="true">
                                            <span class="spinner-border spinner-border-sm" role="status"></span>
                                            <%= editing ? "Saving..." : "Creating competition..." %>
                                        </span>
                                    </button>
                                </div>
                                <% } %>
                            </form>
                        </div>
                    </div>
                </div>

                <div class="col-lg-5" <%= editing ? "hidden" : "" %>>
                    <div class="card h-100 shadow-sm border-0">
                        <div class="card-body p-4">
                            <h2 class="h5 mb-3">Join with an invite</h2>
                            <% if (pendingInvitations == null || pendingInvitations.isEmpty()) { %>
                            <div class="alert alert-info mb-0">No pending invitations right now.</div>
                            <% } else { %>
                            <div class="list-group">
                                <% for (CompetitionInvitationView invitation : pendingInvitations) { %>
                                <div class="list-group-item">
                                    <div class="fw-semibold"><%= com.frankies.bootcamp.util.HtmlText.escape(invitation.getCompetitionName()) %></div>
                                    <div class="text-muted small">
                                        <% if (invitation.getInvitedUserId() != null && !invitation.getInvitedUserId().isBlank()) { %>
                                        This invite is linked to your account.
                                        <% } else { %>
                                        Use the invite from your email to join this competition.
                                        <% } %>
                                    </div>
                                    <div class="d-grid d-sm-flex gap-2 mt-3">
                                        <a class="btn btn-primary" href="<%=pageContextPath%>/invite?token=<%= invitation.getToken() %>">Use invite</a>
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
    </div>
</div>
<script nonce="<%= com.frankies.bootcamp.filter.CspFilter.nonce(request) %>">
    (function () {
        const createForm = document.querySelector('[data-competition-create-form]');
        const createButton = document.querySelector('[data-competition-create-button]');
        if (createForm && createButton) {
            createForm.addEventListener('submit', function (event) {
                if (createButton.disabled || event.defaultPrevented) {
                    return;
                }
                createButton.disabled = true;
                createForm.classList.add('is-submitting');
                createButton.setAttribute('aria-busy', 'true');
            });
        }

        // Two-step wizard: the basics, then which sports count. It is one ordinary form, so everything is submitted together.
        const stepOne = document.querySelector('[data-wizard-step="1"]');
        const stepTwo = document.querySelector('[data-wizard-step="2"]');
        if (createForm && stepOne && stepTwo) {
            const badges = document.querySelectorAll('[data-step-badge]');
            const summary = createForm.querySelector('[data-wizard-summary]');
            const picker = createForm.querySelector('[data-sports-picker]');
            const sportsError = createForm.querySelector('[data-sports-error]');
            const boxes = Array.from(createForm.querySelectorAll('[data-sport-box]'));
            const pickMode = function () {
                const checked = createForm.querySelector('[data-sports-mode]:checked');
                return !!checked && checked.value === 'pick';
            };
            const show = function (step) {
                stepOne.hidden = step !== 1;
                stepTwo.hidden = step !== 2;
                badges.forEach(function (badge) {
                    const active = badge.getAttribute('data-step-badge') === String(step);
                    badge.classList.toggle('bg-primary', active);
                    badge.classList.toggle('bg-secondary', !active);
                });
                window.scrollTo({ top: 0 });
            };
            const updateSummary = function () {
                if (!summary) { return; }
                const value = function (id) { const el = document.getElementById(id); return el ? el.value : ''; };
                const zone = document.getElementById('timezone');
                const chosen = boxes.filter(function (box) { return box.checked; });
                const parts = [
                    value('competitionName'),
                    'starts ' + (value('startDate') || '?') + (value('endDate') ? ', ends ' + value('endDate') : ', no end date'),
                    (zone ? zone.value : ''),
                    'goal ' + (value('startingGoal') || '0') + ' km a week',
                    pickMode() ? (chosen.length + ' sport' + (chosen.length === 1 ? '' : 's') + ' count') : 'every sport counts'
                ];
                summary.textContent = parts.filter(Boolean).join(' · ');
            };
            const syncPicker = function () {
                const picking = pickMode();
                if (picker) { picker.hidden = !picking; }
                boxes.forEach(function (box) { box.disabled = !picking; });
                if (sportsError) { sportsError.hidden = true; }
                updateSummary();
            };
            createForm.querySelector('[data-wizard-next]').addEventListener('click', function () {
                const fields = Array.from(stepOne.querySelectorAll('input, select')).filter(function (el) { return !el.disabled; });
                for (const field of fields) {
                    if (!field.reportValidity()) { return; }
                }
                updateSummary();
                show(2);
            });
            createForm.querySelector('[data-wizard-back]').addEventListener('click', function () { show(1); });
            createForm.querySelectorAll('[data-sports-mode]').forEach(function (radio) { radio.addEventListener('change', syncPicker); });
            boxes.forEach(function (box) { box.addEventListener('change', updateSummary); });
            createForm.querySelectorAll('[data-group-toggle]').forEach(function (button) {
                button.addEventListener('click', function () {
                    const group = button.closest('[data-sport-group]');
                    const on = button.getAttribute('data-group-toggle') === 'all';
                    group.querySelectorAll('[data-sport-box]').forEach(function (box) { box.checked = on; });
                    updateSummary();
                });
            });
            createForm.addEventListener('submit', function (event) {
                if (pickMode() && !boxes.some(function (box) { return box.checked; })) {
                    event.preventDefault();
                    if (sportsError) { sportsError.hidden = false; }
                    createForm.classList.remove('is-submitting');
                    if (createButton) { createButton.disabled = false; createButton.removeAttribute('aria-busy'); }
                }
            }, true);
            syncPicker();
            show(1);
        }

        const timezoneSelect = document.getElementById('timezone');
        const timezoneFilter = document.getElementById('timezoneFilter');
        if (!timezoneSelect || !timezoneFilter || !window.Intl || !Intl.DateTimeFormat) {
            return;
        }
        const detectedTimezone = Intl.DateTimeFormat().resolvedOptions().timeZone;
        if (detectedTimezone && !timezoneSelect.hasAttribute('data-keep') && !timezoneSelect.disabled) {
            timezoneSelect.value = detectedTimezone;
        }

        function filterTimezones() {
            const query = timezoneFilter.value.trim().toLowerCase();
            Array.from(timezoneSelect.options).forEach(function (option) {
                const matches = !query || option.textContent.toLowerCase().includes(query);
                option.hidden = !matches;
            });
            if (timezoneSelect.selectedOptions.length === 0 || timezoneSelect.selectedOptions[0].hidden) {
                const firstVisible = Array.from(timezoneSelect.options).find(function (option) {
                    return !option.hidden;
                });
                if (firstVisible) {
                    timezoneSelect.value = firstVisible.value;
                }
            }
        }

        timezoneFilter.addEventListener('input', filterTimezones);
        filterTimezones();
    })();
</script>
</body>
</html>
