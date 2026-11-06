// 青果个人课表：只读取当前可见的二维表，HTML 由浏览器 DOM 处理。
function collectGuatTimetable(documents, isTableVisible) {
    var tables = [];
    documents.forEach(function(doc) {
        Array.from(doc.querySelectorAll('table[id="mytable"]')).forEach(function(table) {
            if (!isTableVisible(table) || table.rows.length < 2) return;
            var headings = Array.from(table.rows[0].cells).map(function(cell) {
                return cell.textContent.replace(/\s/g, '');
            });
            if (['星期一', '星期二', '星期三', '星期四', '星期五', '星期六', '星期日']
                .every(function(day, index) { return headings[index + 1] === day; }) && headings.length === 8) {
                tables.push(table);
            }
        });
    });
    if (!tables.length) return { error: 'NONE' };
    if (tables.length !== 1) return { error: 'GUAT_AMBIGUOUS' };

    var table = tables[0];
    var courses = [];
    var seen = new Set();
    for (var r = 1; r < table.rows.length; r++) {
        // 上午/下午/晚上标签存在 rowspan；星期始终由七个 td.td 决定，不按行猜节次。
        var cells = Array.from(table.rows[r].cells).filter(function(cell) { return cell.classList.contains('td'); });
        if (cells.length !== 7 || cells.some(function(cell) { return cell.colSpan !== 1; })) {
            return { error: 'GUAT_INVALID' };
        }
        for (var day = 0; day < cells.length; day++) {
            var cell = cells[day];
            var blocks = Array.from(cell.children).filter(function(element) { return element.tagName === 'DIV'; });
            if (cell.innerText.trim() && !blocks.length) return { error: 'GUAT_INVALID' };
            for (var b = 0; b < blocks.length; b++) {
                var block = blocks[b];
                if (!block.innerText.trim()) continue;
                if (!isTableVisible(block)) return { error: 'GUAT_INVALID' };
                var lines = block.innerText.trim().split(/\r?\n/).map(function(line) { return line.trim(); });
                if (lines.length < 3 || lines.length > 4 || !lines[0]) return { error: 'GUAT_INVALID' };
                var time = lines[2].replace(/\s/g, '').replace(/[，、]/g, ',').replace(/[－—–～~]/g, '-');
                var schedule = time.match(/^(.+)\[(\d{1,2})(?:-(\d{1,2}))?\]$/);
                if (!schedule) return { error: 'GUAT_INVALID' };
                var start = Number(schedule[2]);
                var end = Number(schedule[3] || schedule[2]);
                if (start < 1 || end < start || end > 24) return { error: 'GUAT_INVALID' };
                var weekMatch = schedule[1].match(/^(\d{1,2}(?:-\d{1,2})?(?:,\d{1,2}(?:-\d{1,2})?)*)(?:\(?([单双])(?:周)?\)?)?(?:周)?$/);
                if (!weekMatch) return { error: 'GUAT_INVALID' };
                var weeks = new Set();
                var ranges = weekMatch[1].split(',');
                for (var w = 0; w < ranges.length; w++) {
                    var bounds = ranges[w].split('-').map(Number);
                    var first = bounds[0];
                    var last = bounds.length === 2 ? bounds[1] : first;
                    if (first < 1 || last < first || last > 52) return { error: 'GUAT_INVALID' };
                    for (var week = first; week <= last; week++) {
                        if (!weekMatch[2] || (weekMatch[2] === '单' ? week % 2 === 1 : week % 2 === 0)) weeks.add(week);
                    }
                }
                if (!weeks.size) return { error: 'GUAT_INVALID' };
                var course = {
                    courseName: lines[0], teacher: lines[1], location: lines[3] || '', dayIndex: day,
                    sections: { start: start, end: end },
                    weeks: Array.from(weeks).sort(function(a, b) { return a - b; }).map(function(week) {
                        return { start: week, end: week };
                    })
                };
                // 同一跨节课程可能在两行重复绘制，仅去除全部字段完全相同的重复。
                var key = JSON.stringify(course);
                if (!seen.has(key)) { seen.add(key); courses.push(course); }
            }
        }
    }
    if (!courses.length) return { error: 'GUAT_EMPTY' };
    var notices = [];
    Array.from(table.ownerDocument.body.children).forEach(function(element) {
        if (element.tagName !== 'DIV' || !isTableVisible(element)) return;
        element.innerText.split(/\r?\n/).forEach(function(line) {
            var text = line.trim();
            if (/^注\s*\d+[、.．]/.test(text)) notices.push(text);
        });
    });
    return { courses: courses, notices: notices };
}
