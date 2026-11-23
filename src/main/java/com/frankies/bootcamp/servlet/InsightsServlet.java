package com.frankies.bootcamp.servlet;

import com.frankies.bootcamp.model.BootcampAthlete;
import com.frankies.bootcamp.model.AthleteProfileBlurb;
import com.frankies.bootcamp.model.CompetitionInsights;
import com.frankies.bootcamp.model.CompetitionSummaryView;
import com.frankies.bootcamp.model.PerformanceResponse;
import com.frankies.bootcamp.service.ActivityProcessFacade;
import com.frankies.bootcamp.service.CompetitionInsightsService;
import com.frankies.bootcamp.service.DBService;
import com.frankies.bootcamp.utils.WildflyUtils;
import jakarta.inject.Inject;
import jakarta.servlet.annotation.WebServlet;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.jboss.logging.Logger;

import java.io.IOException;
import java.io.PrintWriter;
import java.sql.SQLException;
import java.text.DecimalFormat;
import java.util.Comparator;
import java.util.List;
import java.util.Map;

@WebServlet(name = "insights", value = "/app/Insights")
public class InsightsServlet extends BootcampServlet {
    private static final Logger log = Logger.getLogger(InsightsServlet.class);

    @Inject
    private ActivityProcessFacade activityProcessFacade;

    @Inject
    private CompetitionInsightsService competitionInsightsService;

    @Inject
    private DBService dbService;

    @Override
    protected void doGet(HttpServletRequest request, HttpServletResponse response) throws IOException {
        BootcampAthlete loggedInAthlete = (BootcampAthlete) request.getAttribute("athlete");
        Long selectedCompetitionId = (Long) request.getAttribute("selectedCompetitionId");
        if (loggedInAthlete == null) {
            response.sendError(HttpServletResponse.SC_BAD_REQUEST);
            return;
        }

        String fragment = trimToEmpty(request.getParameter("fragment"));
        if ("profile".equals(fragment)) {
            renderProfileFragment(request, response, loggedInAthlete, selectedCompetitionId);
            return;
        }

        response.setContentType("text/html");
        PrintWriter out = response.getWriter();
        out.println("<div class='container'>");
        out.println("<h2 class='history-heading'><i class='bi bi-lightbulb-fill'></i> Competition Insights</h2>");
        if (selectedCompetitionId == null) {
            out.println("<div class='alert alert-info'>Select a competition to view insights.</div>");
            out.println("</div>");
            return;
        }

        List<PerformanceResponse> performances = activityProcessFacade.getPerformanceListForCompetition(selectedCompetitionId);
        boolean excludeLatestWeek = selectedCompetitionIsActive(request, selectedCompetitionId);
        CompetitionInsights insights = competitionInsightsService.buildInsights(performances, loggedInAthlete.getId(), excludeLatestWeek);

        out.println("<p class='history-subheading'>Trends, standings, and athlete highlights. Distances stay private. Active competitions use completed weeks only.</p>");
        renderAwards(out, insights, loggedInAthlete.getId());
        renderRankTrend(out, insights, loggedInAthlete.getId());
        renderWeeklyHistory(out, insights);
        renderSportStandings(out, insights);
        out.println("</div>");
    }

    private void renderProfileFragment(HttpServletRequest request, HttpServletResponse response, BootcampAthlete loggedInAthlete, Long selectedCompetitionId) throws IOException {
        String athleteId = trimToEmpty(request.getParameter("athleteId"));
        if (athleteId.isBlank()) {
            athleteId = loggedInAthlete.getId();
        }
        if (athleteId == null || athleteId.isBlank()) {
            response.sendError(HttpServletResponse.SC_BAD_REQUEST, "Athlete is required.");
            return;
        }

        List<PerformanceResponse> performances = activityProcessFacade.getPerformanceListForCompetition(selectedCompetitionId);
        boolean excludeLatestWeek = selectedCompetitionIsActive(request, selectedCompetitionId);
        CompetitionInsights insights = competitionInsightsService.buildInsights(performances, athleteId, excludeLatestWeek);
        CompetitionInsights.AthleteProfileSummary profile = insights.selectedAthleteProfile();
        if (profile == null) {
            response.sendError(HttpServletResponse.SC_NOT_FOUND);
            return;
        }

        response.setContentType("text/html; charset=UTF-8");
        PrintWriter out = response.getWriter();
        AthleteProfileBlurb verifiedBlurb = null;
        try {
            verifiedBlurb = dbService.getVerifiedAthleteProfileBlurb(profile.athleteId());
        } catch (SQLException e) {
            log.warn("Could not load verified athlete profile blurb for " + profile.athleteId(), e);
        }
        String profileSummaryAction = request.getContextPath() + "/app/AthleteProfileSummary";
        String profileSummaryGenerateUrl = request.getContextPath() + "/app/AthleteProfileSummary";
        renderProfileContent(out, profile, verifiedBlurb, loggedInAthlete.getId(), profileSummaryAction, profileSummaryGenerateUrl);
    }

    private void renderAwards(PrintWriter out, CompetitionInsights insights, String loggedInAthleteId) {
        if (insights.awards() == null || insights.awards().isEmpty()) {
            return;
        }
        out.println("<section class='mb-4'>");
        out.println("<h3 class='h5'><i class='bi bi-trophy-fill'></i> Hall of fame</h3>");
        out.println("<p class='text-muted small'>Target hit = 100% of the weekly goal or more. Smashed = 110% or more. Completed weeks only; no distances shown. Open \"Full ranking\" on a card to see everyone.</p>");
        out.println("<div class='row g-3'>");
        for (CompetitionInsights.Award award : insights.awards()) {
            out.println("<div class='col-12 col-md-6 col-lg-4'><div class='card h-100 shadow-sm border-0'><div class='card-body'>");
            out.println("<div class='d-flex align-items-center gap-2 mb-1'>");
            out.println("<i class='bi " + escapeAttribute(award.icon()) + " fs-4'></i>");
            out.println("<h4 class='h6 mb-0'>" + escape(award.title()) + "</h4>");
            out.println("</div>");
            out.println("<div class='fw-semibold'>");
            for (int i = 0; i < award.winners().size(); i++) {
                CompetitionInsights.AwardWinner winner = award.winners().get(i);
                if (i > 0) {
                    out.print(", ");
                }
                out.println(profileLink(winner.athleteId(), winner.athleteName()));
            }
            out.println("</div>");
            out.println("<div class='text-muted small'>" + escape(award.valueDisplay()) + "</div>");
            renderYourStanding(out, award, loggedInAthleteId);
            out.println("<div class='text-muted small mt-1'>" + escape(award.description()) + "</div>");
            renderFullRanking(out, award, loggedInAthleteId);
            out.println("</div></div></div>");
        }
        out.println("</div></section>");
    }

    /** "You: 5 weeks, 2 weeks behind the leader" for the logged-in athlete. */
    private void renderYourStanding(PrintWriter out, CompetitionInsights.Award award, String loggedInAthleteId) {
        if (award.ranking() == null || loggedInAthleteId == null) {
            return;
        }
        CompetitionInsights.AwardEntry mine = award.ranking().stream()
                .filter(entry -> loggedInAthleteId.equals(entry.athleteId()))
                .findFirst()
                .orElse(null);
        if (mine == null || award.ranking().isEmpty()) {
            return;
        }
        CompetitionInsights.AwardEntry leader = award.ranking().get(0);
        StringBuilder text = new StringBuilder("You: ").append(mine.displayValue()).append(" (#").append(mine.rank()).append(")");
        if (mine.rank() == 1) {
            text.append(" \u2013 you're on top");
        } else if (award.unit() != null && !award.unit().isBlank()) {
            long gap = Math.round(leader.sortValue() - mine.sortValue());
            text.append(" \u2013 ").append(gap).append(' ').append(award.unit()).append(gap == 1 ? "" : "s").append(" behind the leader");
        }
        out.println("<div class='small mt-1' style='color:#8a6500;font-weight:600;'>" + escape(text.toString()) + "</div>");
    }

    /** Everyone, ranked, in a native collapsible section (no script needed). */
    private void renderFullRanking(PrintWriter out, CompetitionInsights.Award award, String loggedInAthleteId) {
        if (award.ranking() == null || award.ranking().isEmpty()) {
            return;
        }
        out.println("<details class='mt-2'><summary class='small text-primary' style='cursor:pointer;'>Full ranking</summary>");
        out.println("<table class='table table-sm mb-0 mt-2'><tbody>");
        for (CompetitionInsights.AwardEntry entry : award.ranking()) {
            boolean mine = loggedInAthleteId != null && loggedInAthleteId.equals(entry.athleteId());
            out.println("<tr" + (mine ? " class='table-warning fw-semibold'" : "") + ">"
                    + "<td class='text-muted' style='width:2.2rem;'>" + entry.rank() + "</td>"
                    + "<td>" + profileLink(entry.athleteId(), entry.athleteName()) + "</td>"
                    + "<td class='text-end text-nowrap'>" + escape(entry.displayValue()) + "</td></tr>");
        }
        out.println("</tbody></table></details>");
    }

    private String profileLink(String athleteId, String athleteName) {
        return "<a href='#' data-athlete-profile-id='" + escapeAttribute(athleteId)
                + "' data-athlete-profile-name='" + escapeAttribute(athleteName) + "'>" + escape(athleteName) + "</a>";
    }

    private static final String RANK_TREND_SCRIPT = """
<script nonce="__NONCE__">
(function () {
    var data = __DATA__;
    var host = document.getElementById('rankTrendChart');
    var toggle = document.getElementById('rankTrendToggle');
    if (!host || !data.athletes.length) { return; }
    var NS = 'http://www.w3.org/2000/svg';
    var reduceMotion = window.matchMedia && window.matchMedia('(prefers-reduced-motion: reduce)').matches;
    var me = null;
    data.athletes.forEach(function (a) { if (a.me) { me = a; } });
    var canAnimate = !!me && !reduceMotion && data.weeks > 1;
    var HOLD_MS = 5000;
    var paused = false, visible = false, started = false;
    var raf = null, lastWidth = 0, userTouchAt = 0;
    var anim = null; // everything the frame loop needs from the last render

    function node(tag, attrs, text) {
        var e = document.createElementNS(NS, tag);
        for (var k in attrs) { if (Object.prototype.hasOwnProperty.call(attrs, k)) { e.setAttribute(k, attrs[k]); } }
        if (text !== undefined) { e.textContent = text; }
        return e;
    }
    function box(css) { var d = document.createElement('div'); d.style.cssText = css; return d; }

    function stopLoop() { if (raf) { cancelAnimationFrame(raf); raf = null; } }

    // Finish the gold line in place (used when the reader takes over by touching the chart).
    function showComplete() {
        if (!anim) { return; }
        anim.reveal(0);
        if (anim.sparkle) { anim.sparkle.setAttribute('visibility', 'hidden'); }
    }

    function startLoop() {
        if (!anim || !canAnimate || !visible || paused || raf) { return; }
        anim.phase = 'draw';
        anim.phaseStart = null;
        raf = requestAnimationFrame(frame);
    }

    function frame(ts) {
        raf = null;
        if (!anim || !visible || paused) { return; }
        if (anim.phaseStart === null) { anim.phaseStart = ts; }
        var elapsed = ts - anim.phaseStart;
        anim.gradient.setAttribute('gradientTransform', 'translate(' + ((ts / 9) % 240) + ',0)');
        if (anim.phase === 'draw') {
            var p = Math.min(1, elapsed / anim.drawMs);
            var f = 1 + p * (anim.n - 1);
            var hx = anim.x(f);
            anim.reveal(hx - anim.dot - 2);
            anim.sparkle.setAttribute('visibility', 'visible');
            anim.sparkle.setAttribute('cx', hx);
            anim.sparkle.setAttribute('cy', anim.yAt(f));
            anim.sparkle.setAttribute('r', 6 + 1.5 * Math.sin(ts / 160));
            follow(hx);
            if (p >= 1) { anim.phase = 'hold'; anim.phaseStart = ts; }
        } else {
            anim.sparkle.setAttribute('r', 6 + 2 * Math.sin(ts / 220));
            if (elapsed >= HOLD_MS) { anim.phase = 'draw'; anim.phaseStart = ts; }
        }
        raf = requestAnimationFrame(frame);
    }

    // Keep the drawing head in view, unless the reader is scrolling themselves.
    function follow(hx) {
        if (Date.now() - userTouchAt < 6000) { return; }
        var s = anim.scroller;
        var max = s.scrollWidth - s.clientWidth;
        if (max <= 0) { return; }
        s.scrollLeft = Math.max(0, Math.min(max, hx - s.clientWidth * 0.55));
    }

    function render() {
        var W = host.clientWidth;
        if (!W) { return; }
        lastWidth = W;
        stopLoop();
        var n = data.weeks, m = data.athletes.length;
        var narrow = W < 520;
        var fs = narrow ? 12 : 13;
        var rankW = 22;

        function shorten(name, maxChars) { return name.length > maxChars ? name.slice(0, maxChars - 1) + '\\u2026' : name; }
        var labels = data.athletes.map(function (a) { return shorten(a.name, narrow ? 14 : 24); });
        var longest = Math.max.apply(null, labels.map(function (l) { return l.length; })) + 2;
        var namesW = Math.min(Math.round(W * 0.42), rankW + Math.round(longest * fs * 0.56) + 12);
        var fit = Math.max(6, Math.floor((namesW - rankW - 12) / (fs * 0.56)));
        labels = data.athletes.map(function (a) { return shorten(a.name, fit); });

        var viewW = W - namesW;
        var padL = 16, padR = 16;
        var spacing = n > 1 ? Math.max(narrow ? 26 : 16, (viewW - padL - padR) / (n - 1)) : 0;
        var plotW = n > 1 ? padL + padR + (n - 1) * spacing : viewW;
        var top = 26, bottom = 30;
        var targetH = narrow ? 420 : 440;   // roughly the original chart height, a touch taller
        var rowH = m > 1 ? Math.max(15, Math.min(30, (targetH - top - bottom) / (m - 1))) : 30;
        var plotH = Math.max(1, m - 1) * rowH;
        var H = top + plotH + bottom;
        var dot = narrow ? 3 : 3.5;

        function x(week) { return n <= 1 ? plotW / 2 : padL + (n - week) * spacing; }
        function y(rank) { return m <= 1 ? top + plotH / 2 : top + (rank - 1) * (plotH / (m - 1)); }
        function yAt(f) {
            var i = Math.max(1, Math.min(n, Math.floor(f))), j = Math.min(n, i + 1);
            var r = me.ranks[i - 1] + (me.ranks[j - 1] - me.ranks[i - 1]) * (f - i);
            return y(r);
        }

        // ---- names column (stays put while the chart scrolls)
        var names = node('svg', { width: namesW, height: H, role: 'img', 'aria-label': 'Athletes by current rank', style: 'flex:0 0 auto;display:block' });
        for (var r = 1; r <= m; r++) {
            names.appendChild(node('text', { x: rankW - 4, y: y(r) + 4, 'text-anchor': 'end', 'font-size': 10, fill: '#868e96' }, String(r)));
        }
        // One name per athlete, placed on the row that athlete held in the week at the LEFT EDGE of the view.
        // As the chart scrolls (or the gold line draws) the names move to match, so every row always has names.
        var weekLabel = node('text', { x: namesW - 6, y: 14, 'text-anchor': 'end', 'font-size': 10, 'font-weight': 700, fill: '#6c757d' }, '');
        names.appendChild(weekLabel);
        var nameNodes = data.athletes.map(function (a, i) {
            var link = node('a', { href: '#', 'data-athlete-profile-id': a.id, 'data-athlete-profile-name': a.name, style: 'cursor:pointer' });
            var label = node('text', { x: namesW - 6, y: 0, 'text-anchor': 'end', 'font-size': fs,
                fill: a.me ? '#8a6500' : a.color, 'font-weight': a.me ? 700 : 400, style: 'text-decoration:underline;' },
                (a.me ? '\\u2605 ' : '') + labels[i]);
            link.appendChild(label);
            names.appendChild(link);
            return label;
        });
        var shownWeek = 0;
        function showWeek(week) {
            week = Math.max(1, Math.min(n, week));
            if (week === shownWeek) { return; }
            shownWeek = week;
            var groups = {};
            data.athletes.forEach(function (a, i) { var r = a.ranks[week - 1]; (groups[r] = groups[r] || []).push(i); });
            data.athletes.forEach(function (a, i) {
                var r = a.ranks[week - 1];
                var group = groups[r];
                var offset = (group.indexOf(i) - (group.length - 1) / 2) * (fs - 1);
                nameNodes[i].setAttribute('y', y(r) + 4 + offset);
            });
            weekLabel.textContent = 'Week ' + week;
        }
        showWeek(n);

        // ---- scrolling plot
        var svg = node('svg', { width: plotW, height: H, role: 'img', 'aria-label': 'Athlete position over time chart', style: 'display:block' });
        var defs = node('defs', {});
        var clip = node('clipPath', { id: 'rtClip' });
        var clipRect = node('rect', { x: 0, y: 0, width: plotW, height: H });
        clip.appendChild(clipRect);
        defs.appendChild(clip);
        var gradient = node('linearGradient', { id: 'rtGold', gradientUnits: 'userSpaceOnUse', x1: 0, y1: 0, x2: 240, y2: 0, spreadMethod: 'repeat' });
        [['0', '#b8860b'], ['0.3', '#ffd700'], ['0.5', '#fff6c2'], ['0.7', '#ffd700'], ['1', '#b8860b']].forEach(function (s) {
            gradient.appendChild(node('stop', { offset: s[0], 'stop-color': s[1] }));
        });
        defs.appendChild(gradient);
        var glow = node('filter', { id: 'rtGlow', x: '-10%', y: '-30%', width: '120%', height: '160%' });
        glow.appendChild(node('feGaussianBlur', { 'in': 'SourceGraphic', stdDeviation: 3, result: 'b' }));
        var merge = node('feMerge', {});
        merge.appendChild(node('feMergeNode', { 'in': 'b' }));
        merge.appendChild(node('feMergeNode', { 'in': 'SourceGraphic' }));
        glow.appendChild(merge);
        defs.appendChild(glow);
        svg.appendChild(defs);

        for (var g = 1; g <= m; g++) {
            svg.appendChild(node('line', { x1: 0, y1: y(g), x2: plotW, y2: y(g), stroke: '#e9ecef', 'stroke-width': 1 }));
        }
        var minGap = fs * 3.2;
        var step = Math.max(1, Math.ceil(minGap / Math.max(1, spacing)));
        var shown = [];
        for (var w = 1; w <= n; w += step) { shown.push(w); }
        if (shown[shown.length - 1] !== n) {
            if ((n - shown[shown.length - 1]) * spacing >= minGap) { shown.push(n); } else { shown[shown.length - 1] = n; }
        }
        shown.forEach(function (week) {
            svg.appendChild(node('line', { x1: x(week), y1: top, x2: x(week), y2: top + plotH, stroke: '#f1f3f5', 'stroke-width': 1 }));
            svg.appendChild(node('text', { x: x(week), y: top + plotH + 20, 'text-anchor': 'middle', 'font-size': 12, fill: '#6c757d' },
                step === 1 ? 'W' + week : String(week)));
        });

        function addLine(parent, a, color, width, dotColor, dotRadius, opacity) {
            var pts = a.ranks.map(function (rank, i) { return x(i + 1) + ',' + y(rank); }).join(' ');
            var line = node('polyline', { points: pts, fill: 'none', stroke: color, 'stroke-width': width, 'stroke-linecap': 'round', 'stroke-linejoin': 'round', opacity: opacity });
            parent.appendChild(line);
            a.ranks.forEach(function (rank, i) {
                var c = node('circle', { cx: x(i + 1), cy: y(rank), r: dotRadius, fill: dotColor, opacity: opacity });
                c.appendChild(node('title', {}, a.name + ' Week ' + (i + 1) + ': #' + rank));
                parent.appendChild(c);
            });
        }
        // everyone else: still, a little quieter
        data.athletes.forEach(function (a) {
            if (!a.me) { addLine(svg, a, a.color, narrow ? 2 : 2.4, a.color, narrow ? 2.4 : 3, me ? 0.6 : 1); }
        });

        var sparkle = null;
        if (me) {
            var clipped = node('g', { 'clip-path': 'url(#rtClip)' });
            var shiny = node('g', { filter: 'url(#rtGlow)' });
            addLine(shiny, me, 'url(#rtGold)', narrow ? 4.5 : 5, '#ffe066', dot + 0.5, 1);
            clipped.appendChild(shiny);
            svg.appendChild(clipped);
            sparkle = node('circle', { cx: 0, cy: 0, r: 6, fill: '#fffbe0', stroke: '#ffd700', 'stroke-width': 2, filter: 'url(#rtGlow)', visibility: 'hidden' });
            svg.appendChild(sparkle);
        }

        // ---- assemble
        host.innerHTML = '';
        host.style.display = 'block';
        var row = box('display:flex;align-items:flex-start;');
        var scroller = box('flex:1 1 0%;min-width:0;overflow-x:auto;-webkit-overflow-scrolling:touch;');
        row.appendChild(names);
        scroller.appendChild(svg);
        row.appendChild(scroller);
        host.appendChild(row);
        var scrollable = plotW > viewW + 1;
        var caption = box('font-size:11px;color:#868e96;text-align:center;margin-top:4px;');
        caption.textContent = 'Week number, latest on the left' + (scrollable ? '. Swipe sideways to scroll.' : '.');
        host.appendChild(caption);
        // Touching the chart means "let me look": stop the animation, show the whole gold line, and leave scrolling to the reader.
        ['touchstart', 'wheel', 'mousedown'].forEach(function (evt) {
            scroller.addEventListener(evt, function () {
                userTouchAt = Date.now();
                if (canAnimate && !paused) { paused = true; setToggleLabel(); stopLoop(); showComplete(); }
            }, { passive: true });
        });
        var scrollTick = false;
        scroller.addEventListener('scroll', function () {
            if (scrollTick) { return; }
            scrollTick = true;
            requestAnimationFrame(function () {
                scrollTick = false;
                showWeek(Math.round(n - (scroller.scrollLeft - padL) / Math.max(1, spacing)));
            });
        }, { passive: true });

        function reveal(edge) {
            clipRect.setAttribute('x', Math.max(0, edge));
            clipRect.setAttribute('width', Math.max(0, plotW - edge));
        }
        anim = { n: n, x: x, yAt: yAt, dot: dot, reveal: reveal, gradient: gradient, sparkle: sparkle, scroller: scroller,
                 drawMs: Math.min(8000, Math.max(4000, n * 110)), phase: 'draw', phaseStart: null,
                 showWeek: showWeek, padL: padL, spacing: spacing };

        if (toggle) { toggle.style.display = canAnimate ? '' : 'none'; }
        if (canAnimate && !paused) {
            reveal(x(1) + dot + 2);         // nothing drawn yet; the gold line starts at Week 1 on the right
            scroller.scrollLeft = scroller.scrollWidth;
            showWeek(Math.round(n - (scroller.scrollLeft - padL) / Math.max(1, spacing)));
            startLoop();
        } else {
            reveal(0);
            scroller.scrollLeft = 0;
        }
    }

    function setToggleLabel() {
        if (toggle) { toggle.innerHTML = paused ? "<i class='bi bi-play-fill'></i> Play" : "<i class='bi bi-pause-fill'></i> Pause"; }
    }
    if (toggle) {
        setToggleLabel();
        toggle.addEventListener('click', function () {
            paused = !paused;
            setToggleLabel();
            if (paused) { stopLoop(); } else { startLoop(); }
        });
    }

    var resizeTimer = null;
    window.addEventListener('resize', function () {
        clearTimeout(resizeTimer);
        resizeTimer = setTimeout(function () {
            if (started && host.clientWidth && host.clientWidth !== lastWidth) { render(); }
        }, 150);
    });

    // The Insights tab can sit hidden, and there is no point animating off screen: run only while visible.
    if ('IntersectionObserver' in window) {
        new IntersectionObserver(function (entries) {
            entries.forEach(function (entry) {
                visible = entry.isIntersecting;
                if (visible && !started && host.clientWidth) { started = true; render(); }
                else if (visible) { startLoop(); }
                else { stopLoop(); }
            });
        }, { threshold: 0.2 }).observe(host);
    } else {
        visible = true; started = true; render();
    }
})();
</script>
""";

    private void renderRankTrend(PrintWriter out, CompetitionInsights insights, String loggedInAthleteId) {
        out.println("<section class='mb-4'>");
        out.println("<div class='d-flex align-items-center justify-content-between gap-2'>");
        out.println("<h3 class='h5 mb-0'>Position over time</h3>");
        out.println("<button type='button' class='btn btn-sm btn-outline-secondary' id='rankTrendToggle'><i class='bi bi-pause-fill'></i> Pause</button>");
        out.println("</div>");
        out.println("<p class='text-muted small mt-2'>Each line shows weekly overall rank based on cumulative points. Higher is better. Your line is the golden one. Tap a name for their profile.</p>");
        if (insights.rankTrends().isEmpty() || insights.rankTrends().get(0).positions().isEmpty()) {
            out.println("<div class='alert alert-info'>No completed weeks are available for the rank graph yet.</div>");
            out.println("</section>");
            return;
        }

        int weekCount = insights.rankTrends().stream()
                .flatMap(trend -> trend.positions().stream())
                .mapToInt(CompetitionInsights.RankPosition::weekNumber)
                .max()
                .orElse(1);
        List<CompetitionInsights.RankTrend> trends = insights.rankTrends().stream()
                .sorted(Comparator.comparingInt(this::currentRank)
                        .thenComparing(trend -> trend.athleteName().toLowerCase()))
                .toList();

        StringBuilder json = new StringBuilder("{\"weeks\":").append(weekCount).append(",\"athletes\":[");
        for (int i = 0; i < trends.size(); i++) {
            CompetitionInsights.RankTrend trend = trends.get(i);
            if (i > 0) {
                json.append(',');
            }
            json.append("{\"id\":").append(jsonString(trend.athleteId()))
                    .append(",\"name\":").append(jsonString(trend.athleteName()))
                    .append(",\"color\":").append(jsonString(chartColor(i)))
                    .append(",\"me\":").append(trend.athleteId() != null && trend.athleteId().equals(loggedInAthleteId))
                    .append(",\"ranks\":[");
            List<CompetitionInsights.RankPosition> positions = trend.positions().stream()
                    .sorted(Comparator.comparingInt(CompetitionInsights.RankPosition::weekNumber))
                    .toList();
            for (int p = 0; p < positions.size(); p++) {
                if (p > 0) {
                    json.append(',');
                }
                json.append(positions.get(p).rank());
            }
            json.append("]}");
        }
        json.append("]}");

        out.println("<div class='rank-trend-card border rounded p-2 bg-white' id='rankTrendChart' style='min-height:200px;'></div>");
        out.println(RANK_TREND_SCRIPT.replace("__NONCE__", com.frankies.bootcamp.filter.CspFilter.currentNonce()).replace("__DATA__", json));
        out.println("</section>");
    }

    /** A JSON string literal that is also safe inside an inline script. */
    private String jsonString(String value) {
        String text = value == null ? "" : value;
        StringBuilder sb = new StringBuilder("\"");
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            switch (c) {
                case '"' -> sb.append("\\\"");
                case '\\' -> sb.append("\\\\");
                case '<' -> sb.append("\\u003c");
                case '>' -> sb.append("\\u003e");
                case '&' -> sb.append("\\u0026");
                case '\n' -> sb.append("\\n");
                case '\r' -> sb.append("\\r");
                case '\t' -> sb.append("\\t");
                default -> {
                    if (c < 0x20 || c == 0x2028 || c == 0x2029) {
                        sb.append(String.format("\\u%04x", (int) c));
                    } else {
                        sb.append(c);
                    }
                }
            }
        }
        return sb.append('"').toString();
    }

    private void renderWeeklyHistory(PrintWriter out, CompetitionInsights insights) {
        out.println("<section class='mb-4'>");
        out.println("<h3 class='h5'>Week-by-week leaderboard winners</h3>");
        List<CompetitionInsights.WeeklyLeaderboard> leaderboards = insights.weeklyLeaderboards();
        List<CompetitionInsights.WeeklyLeaderboard> visibleLeaderboards = leaderboards.stream()
                .filter(leaderboard -> !leaderboard.entries().isEmpty())
                .toList();
        if (visibleLeaderboards.isEmpty()) {
            out.println("<div class='alert alert-info'>No weekly history is available yet.</div>");
            out.println("</section>");
            return;
        }

        out.println("<div class='card shadow-sm border-0'>");
        out.println("<div class='card-body'>");
        out.println("<div class='d-flex flex-wrap gap-2 align-items-center justify-content-between mb-3'>");
        out.println("<div class='btn-group' role='group' aria-label='Week navigation'>");
        out.println("<button type='button' class='btn btn-outline-secondary' id='weekHistoryPrevBtn' aria-label='Previous week'><i class='bi bi-chevron-left'></i></button>");
        out.println("<button type='button' class='btn btn-outline-secondary' id='weekHistoryNextBtn' aria-label='Next week'><i class='bi bi-chevron-right'></i></button>");
        out.println("</div>");
        out.println("<div class='flex-grow-1' style='min-width: 14rem; max-width: 24rem;'>");
        out.println("<label class='form-label mb-1' for='weekHistoryWeekSelect'>Choose a week</label>");
        out.println("<select class='form-select' id='weekHistoryWeekSelect'>");
        for (int i = 0; i < visibleLeaderboards.size(); i++) {
            CompetitionInsights.WeeklyLeaderboard leaderboard = visibleLeaderboards.get(i);
            out.println("<option value='" + i + "'>Week " + leaderboard.weekNumber() + "</option>");
        }
        out.println("</select>");
        out.println("</div>");
        out.println("</div>");

        out.println("<div class='border rounded p-3 bg-light' aria-live='polite'>");
        out.println("<div class='d-flex justify-content-between align-items-start gap-3 flex-wrap mb-2'>");
        out.println("<div>");
        out.println("<div class='text-muted small'>Selected week</div>");
        out.println("<div class='h4 mb-0' id='weekHistoryLabel'></div>");
        out.println("</div>");
        out.println("<div class='text-end'>");
        out.println("<div class='text-muted small'>Leader</div>");
        out.println("<div class='fw-semibold' id='weekHistoryLeader'></div>");
        out.println("</div>");
        out.println("</div>");
        out.println("<div class='row g-3'>");
        out.println("<div class='col-md-4'><div class='card h-100'><div class='card-body'><div class='text-muted small'>Points</div><div class='h5 mb-0' id='weekHistoryPoints'></div></div></div></div>");
        out.println("<div class='col-md-8'><div class='card h-100'><div class='card-body'><div class='text-muted small'>Top three</div><div class='fw-semibold' id='weekHistoryTopThree'></div></div></div></div>");
        out.println("</div>");
        out.println("</div>");
        out.println("</div>");
        out.println("</div></section>");

        out.println("<script nonce=\"" + com.frankies.bootcamp.filter.CspFilter.currentNonce() + "\">");
        out.println("(function () {");
        out.println("const weeks = [");
        for (int i = 0; i < visibleLeaderboards.size(); i++) {
            CompetitionInsights.WeeklyLeaderboard leaderboard = visibleLeaderboards.get(i);
            CompetitionInsights.RankedAthleteMetric leader = leaderboard.entries().get(0);
            out.println("{weekNumber:" + leaderboard.weekNumber()
                    + ", leader:" + jsString(leader.athleteName())
                    + ", points:" + jsString(format(leader.sortValue()))
                    + ", topThree:" + jsString(topThree(leaderboard))
                    + "}" + (i < visibleLeaderboards.size() - 1 ? "," : ""));
        }
        out.println("];");
        out.println("const select = document.getElementById('weekHistoryWeekSelect');");
        out.println("const prev = document.getElementById('weekHistoryPrevBtn');");
        out.println("const next = document.getElementById('weekHistoryNextBtn');");
        out.println("const label = document.getElementById('weekHistoryLabel');");
        out.println("const leader = document.getElementById('weekHistoryLeader');");
        out.println("const points = document.getElementById('weekHistoryPoints');");
        out.println("const topThree = document.getElementById('weekHistoryTopThree');");
        out.println("if (!select || !prev || !next || !label || !leader || !points || !topThree || !weeks.length) { return; }");
        out.println("let index = 0;");
        out.println("function renderWeek(nextIndex) {");
        out.println("index = Math.max(0, Math.min(weeks.length - 1, nextIndex));");
        out.println("const week = weeks[index];");
        out.println("select.value = String(index);");
        out.println("label.textContent = 'Week ' + week.weekNumber;");
        out.println("leader.textContent = week.leader;");
        out.println("points.textContent = week.points;");
        out.println("topThree.textContent = week.topThree;");
        out.println("prev.disabled = index === 0;");
        out.println("next.disabled = index === weeks.length - 1;");
        out.println("}");
        out.println("select.addEventListener('change', function () { renderWeek(parseInt(select.value, 10)); });");
        out.println("prev.addEventListener('click', function () { renderWeek(index - 1); });");
        out.println("next.addEventListener('click', function () { renderWeek(index + 1); });");
        out.println("renderWeek(0);");
        out.println("})();");
        out.println("</script>");
    }

    private void renderSportStandings(PrintWriter out, CompetitionInsights insights) {
        out.println("<section class='mb-4'>");
        out.println("<h3 class='h5'>Sport-specific standings</h3>");
        out.println("<p class='text-muted small'>Rankings only; athlete distances are not shown.</p>");
        out.println("<div class='row g-3'>");
        for (CompetitionInsights.SportStanding standing : insights.sportStandings()) {
            out.println("<div class='col-md-6 col-lg-4'><div class='card h-100'><div class='card-body'>");
            out.println("<h4 class='h6'>" + escape(standing.sportType()) + "</h4><ol class='mb-0'>");
            for (CompetitionInsights.RankedAthleteMetric entry : standing.entries().stream().limit(5).toList()) {
                out.println("<li>" + escape(entry.athleteName()) + "</li>");
            }
            out.println("</ol></div></div></div>");
        }
        out.println("</div></section>");
    }

    private void renderProfileContent(PrintWriter out, CompetitionInsights.AthleteProfileSummary profile, AthleteProfileBlurb blurb, String loggedInAthleteId, String profileSummaryAction, String profileSummaryGenerateUrl) {
        out.println("<div class='d-flex align-items-center gap-3 mb-3'>");
        if (profile.profileMedium() != null && !profile.profileMedium().isBlank()) {
            out.println("<img src='" + escapeAttribute(profile.profileMedium()) + "' alt='' class='rounded-circle border' style='width:56px;height:56px;object-fit:cover;' onerror=\"this.style.display='none';this.nextElementSibling.classList.remove('d-none');\">");
            out.println("<span class='rounded-circle border d-none d-inline-flex align-items-center justify-content-center' style='width:56px;height:56px;'><i class='bi bi-person'></i></span>");
        } else {
            out.println("<span class='rounded-circle border d-inline-flex align-items-center justify-content-center' style='width:56px;height:56px;'><i class='bi bi-person'></i></span>");
        }
        out.println("<div><div class='fw-semibold'>" + escape(profile.athleteName()) + "</div><div class='text-muted small'>Strava athlete</div></div>");
        out.println("</div>");
        renderProfileBlurb(out, profile, blurb, loggedInAthleteId, profileSummaryAction, profileSummaryGenerateUrl);
        out.println("<div class='row g-3'>");
        metric(out, "Overall rank", "#" + profile.overallRank());
        metric(out, "Points to current week", format(profile.totalScore()));
        metric(out, "Current week progress", format(profile.currentWeekPercentOfGoal() * 100) + "%");
        metric(out, "Active weeks", String.valueOf(profile.activeWeeks()));
        metric(out, "Goal-crusher weeks", String.valueOf(profile.goalCrushWeeks()));
        metric(out, "Sick weeks", String.valueOf(profile.sickWeeks()));
        metric(out, "Strongest sport", profile.strongestSport());
        metric(out, "Best week", profile.bestWeekNumber() == 0 ? "-" : "Week " + profile.bestWeekNumber());
        metric(out, "Best week points", format(profile.bestWeekScore()));
        out.println("</div>");
        if (!profile.milestones().isEmpty()) {
            out.println("<div class='mt-3'><strong>Milestones</strong><ul class='mb-0'>");
            for (String milestone : profile.milestones()) {
                out.println("<li>" + escape(milestone) + "</li>");
            }
            out.println("</ul></div>");
        }
        renderPerformanceSummary(out, profile, profileSummaryGenerateUrl);
    }

    private void renderProfileBlurb(PrintWriter out, CompetitionInsights.AthleteProfileSummary profile, AthleteProfileBlurb blurb, String loggedInAthleteId, String profileSummaryAction, String profileSummaryGenerateUrl) {
        boolean ownProfile = profile.athleteId().equals(loggedInAthleteId);
        boolean verified = blurb != null && blurb.verified();
        String badgeClass = verified ? "text-bg-success" : "text-bg-warning";
        String badgeText = verified ? "Verified" : "Generated / Unverified";
        String generateUrl = profileSummaryGenerateUrl + "?athleteId=" + escapeAttribute(profile.athleteId());

        out.println("<div class='card border-info mb-3 ai-profile-blurb'" + (verified ? "" : " data-ai-blurb-athlete-id='" + escapeAttribute(profile.athleteId()) + "' data-ai-blurb-url='" + escapeAttribute(generateUrl) + "'") + "><div class='card-body'>");
        out.println("<div class='d-flex justify-content-between align-items-start gap-2 mb-2'>");
        out.println("<h4 class='h6 mb-0'>Profile</h4>");
        out.println("<span class='badge " + badgeClass + "'>" + badgeText + "</span>");
        out.println("</div>");
        if (ownProfile) {
            out.println("<form method='post' action='" + escapeAttribute(profileSummaryAction) + "' data-profile-form>");
            out.println("<input type='hidden' name='athleteId' value='" + escapeAttribute(profile.athleteId()) + "'>");
            out.println("<textarea name='summaryText' class='form-control' rows='4' maxlength='600'" + (verified ? "" : " disabled") + ">"
                    + escape(verified ? blurb.text() : "Generating profile summary...") + "</textarea>");
            out.println("<div class='form-text'>Only accepted profiles are saved globally. Clear this box and save to go back to generated profiles.</div>");
            out.println("<button type='submit' class='btn btn-sm btn-primary mt-2' disabled>" + (verified ? "Save changes" : "Accept and save") + "</button>");
            out.println("</form>");
        } else {
            out.println("<p class='mb-0' data-ai-blurb-text>" + escape(verified ? blurb.text() : "Generating profile summary...") + "</p>");
        }
        out.println("</div></div>");
    }

    private void renderPerformanceSummary(PrintWriter out, CompetitionInsights.AthleteProfileSummary profile, String profileSummaryGenerateUrl) {
        String generateUrl = profileSummaryGenerateUrl + "?athleteId=" + escapeAttribute(profile.athleteId()) + "&summaryType=performance";
        out.println("<div class='card border-secondary mt-3 ai-profile-blurb' data-ai-blurb-athlete-id='"
                + escapeAttribute(profile.athleteId()) + "' data-ai-blurb-url='" + escapeAttribute(generateUrl) + "'><div class='card-body'>");
        out.println("<div class='d-flex justify-content-between align-items-start gap-2 mb-2'>");
        out.println("<h4 class='h6 mb-0'>Performance summary</h4>");
        out.println("</div>");
        out.println("<p class='mb-0' data-ai-blurb-text>Generating performance summary...</p>");
        out.println("</div></div>");
    }

    private void metric(PrintWriter out, String label, String value) {
        out.println("<div class='col-6 col-md-3'><div class='border rounded p-3 h-100'><div class='text-muted small'>"
                + escape(label) + "</div><div class='fw-bold'>" + escape(value) + "</div></div></div>");
    }

    private String topThree(CompetitionInsights.WeeklyLeaderboard leaderboard) {
        return leaderboard.entries().stream()
                .limit(3)
                .map(entry -> "#" + entry.rank() + " " + escape(entry.athleteName()))
                .reduce((left, right) -> left + ", " + right)
                .orElse("-");
    }

    private String chartColor(int index) {
        String[] colors = {"#0d6efd", "#dc3545", "#198754", "#fd7e14", "#6f42c1", "#20c997", "#d63384", "#0dcaf0", "#ffc107", "#6610f2"};
        return colors[index % colors.length];
    }

    private int currentRank(CompetitionInsights.RankTrend trend) {
        if (trend.positions().isEmpty()) {
            return Integer.MAX_VALUE;
        }
        return trend.positions().get(trend.positions().size() - 1).rank();
    }

    @SuppressWarnings("unchecked")
    private boolean selectedCompetitionIsActive(HttpServletRequest request, long selectedCompetitionId) {
        Object activeCompetitions = request.getAttribute("activeCompetitions");
        if (!(activeCompetitions instanceof List<?> competitions)) {
            return false;
        }
        return competitions.stream()
                .filter(CompetitionSummaryView.class::isInstance)
                .map(CompetitionSummaryView.class::cast)
                .anyMatch(competition -> competition.getId() == selectedCompetitionId);
    }

    private String format(double value) {
        return new DecimalFormat("#.##").format(value);
    }

    private String escape(String value) {
        return WildflyUtils.escape(value == null ? "" : value);
    }

    private String escapeAttribute(String value) {
        return escape(value).replace("'", "&#39;");
    }

    private String jsString(String value) {
        String safe = value == null ? "" : value;
        return "'" + safe
                .replace("\\", "\\\\")
                .replace("'", "\\'")
                .replace("\r", "\\r")
                .replace("\n", "\\n") + "'";
    }

    private String trimToEmpty(String value) {
        return value == null ? "" : value.trim();
    }
}
