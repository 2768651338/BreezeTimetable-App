// Keep in sync with the HarmonyOS raw resource.
function findTimetableLinks(documents, isVisible) {
    var limit = 8;
    var links = [];
    var embedded = [];
    var seen = new Set();
    var seenEmbedded = new Set();
    var page = new URL(location.href);
    var scheduleLabel = /课表|课程表|上课安排|timetable|(?:class|course)\s+schedule/i;
    var schedulePath = /timetable|(?:class|course)[-_]?schedule|xskb|kbtable|kbcx|grkb|xsxkqk/i;
    var accountAction = /(?:^|\/)(?:login|logout|signin|signout|authenticate|authorize)(?:[./_-]|$)/i;

    function add(element, source, label, isFrame) {
        var raw = element.getAttribute(source);
        if (!raw || !raw.trim() || raw.trim().startsWith('#')) return;
        var target;
        try { target = new URL(raw, element.baseURI); } catch (_) { return; }
        if (target.protocol !== 'https:' || !target.hostname || target.username || target.password ||
            target.href.length > 2048 || target.href === page.href || target.href === element.ownerDocument.URL || seen.has(target.href) ||
            accountAction.test(target.pathname) || !isVisible(element)) return;

        var identified = scheduleLabel.test(label) || schedulePath.test(target.pathname);
        if (isFrame && !identified) {
            var rect = element.getBoundingClientRect();
            if (rect.width < 120 || rect.height < 80) return;
        } else if (!identified) {
            return;
        }

        var candidate = { url: target.href, label: label.trim().slice(0, 80) || (isFrame ? '嵌入页面' : '课表链接') };
        if (identified) {
            seen.add(target.href);
            links.push(candidate);
        } else if (embedded.length < limit && !seenEmbedded.has(target.href)) {
            seenEmbedded.add(target.href);
            embedded.push(candidate);
        }
    }

    // Offered navigation is always a user choice, even with a single result.
    for (var d = 0; d < documents.length && links.length < limit; d++) {
        var frames = documents[d].querySelectorAll('iframe[src], frame[src]');
        for (var f = 0; f < frames.length && links.length < limit; f++) {
            if (frames[f].hasAttribute('srcdoc')) continue;
            var title = frames[f].getAttribute('title') || frames[f].getAttribute('aria-label') || '';
            add(frames[f], 'src', title, true);
        }
        var anchors = documents[d].querySelectorAll('a[href]:not([download])');
        for (var a = 0; a < anchors.length && links.length < limit; a++) {
            var label = anchors[a].innerText || anchors[a].getAttribute('aria-label') || anchors[a].title || '';
            add(anchors[a], 'href', label, false);
        }
    }
    for (var i = 0; i < embedded.length && links.length < limit; i++) {
        if (seen.has(embedded[i].url)) continue;
        seen.add(embedded[i].url);
        links.push(embedded[i]);
    }
    return links;
}
