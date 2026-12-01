package com.gl4a.utils;

import android.widget.TextView;

import com.gl4a.ServiceFactory;
import com.gl4a.gitlab.model.GitLabComment;
import com.gl4a.gitlab.model.GitLabDiff;
import com.gl4a.gitlab.service.GitLabCommitService;
import com.gl4a.gitlab.service.GitLabRepositoryService;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

import io.reactivex.Single;
import io.reactivex.schedulers.Schedulers;

/**
 * The code lines a diff thread was started on, like GitLab web shows above the first comment
 * (#179): the same lines as GitLab, up to 16 lines of the diff hunk up to the commented line,
 * with +/- markers and the old and new line numbers (#355). Only where GitLab doesn't give
 * them (truncatedDiffLines, GitLab 19.1 and later, loaded with the notes by
 * NoteReactionsLoader): these are of the thread's current position, so of the latest version
 * when the thread is still on it, where GitLab's are of the version it was started on.
 * Taken from the compare of the thread's base_sha..head_sha (cached per version, so several
 * threads on one version share a request); falls back to plain file lines at that version.
 */
public final class DiffSnippetLoader {
    /** GitLab's NUMBER_OF_TRUNCATED_DIFF_LINES (discussion_on_diff.rb), the target included. */
    private static final int TRUNCATED_LINES = 16;
    /** GitLab's UNFOLD_CONTEXT_SIZE (lines_unfolder.rb): lines unfolded above a thread's line. */
    private static final int UNFOLD_CONTEXT = 3;
    private static final Map<String, Single<List<GitLabDiff>>> sCompares = new ConcurrentHashMap<>();
    private static final Map<String, List<Line>> sSnippets = new ConcurrentHashMap<>();

    private DiffSnippetLoader() {}

    /** One snippet line; shown by {@link #show} with the caller's theme (#179). */
    public static class Line {
        final char type;   // '+', '-' or ' '
        final int oldNo, newNo;
        final String text;
        Line(char type, int oldNo, int newNo, String text) {
            this.type = type; this.oldNo = oldNo; this.newNo = newNo; this.text = text;
        }
    }

    private static String key(GitLabComment.DiffPosition pos) {
        String path = pos.newLine != null ? pos.newPath : pos.oldPath;
        return pos.baseSha + ".." + pos.headSha + ":" + path + ":" + pos.oldLine + ":" + pos.newLine;
    }

    /**
     * The snippet lines when already loaded, else null: a row shown again draws them right
     * away, at its full height, instead of growing by up to 16 lines a moment later (#355).
     */
    public static List<Line> loaded(GitLabComment.DiffPosition pos) {
        return sSnippets.get(key(pos));
    }

    /** The snippet lines; empty if they can't be loaded. Show with {@link #show}. */
    public static Single<List<Line>> load(String owner, String repo,
            GitLabComment.DiffPosition pos) {
        String key = key(pos);
        List<Line> cached = sSnippets.get(key);
        if (cached != null) return Single.just(cached);
        return SingleFactory.getProjectId(owner, repo)
                .flatMap(projectId -> compare(projectId, pos)
                        .flatMap(diffs -> {
                            List<Line> lines = fromDiffs(diffs, pos);
                            if (!lines.isEmpty()) return Single.just(lines);
                            // A line outside the changed lines (GitLab shows unchanged lines
                            // around them to comment on): the file's lines up to it, after
                            // the changed lines just above it in their colours, as GitLab
                            // unfolds them for the thread (#368, #355)
                            GitLabDiff diff = findDiff(diffs, pos);
                            if (diff != null && pos.newLine != null) {
                                return rawLines(projectId, pos.newPath, pos.headSha)
                                        .map(file -> unfold(diff.diff, file, pos.newLine))
                                        .flatMap(unfolded -> !unfolded.isEmpty()
                                                ? Single.just(unfolded)
                                                : fromFile(projectId, pos));
                            }
                            // A line in no hunk (unchanged): the file's own lines, as GitLab's
                            return fromFile(projectId, pos);
                        })
                        .doOnSuccess(lines -> {
                            if (!lines.isEmpty()) sSnippets.put(key, lines);
                        })
                        // The comparison failed (no network, cut short): the file's lines
                        // meanwhile, without the diff's colours, and not kept, so the next
                        // showing asks again (#355)
                        .onErrorResumeNext(error -> fromFile(projectId, pos)));
    }

    private static Single<List<GitLabDiff>> compare(long projectId, GitLabComment.DiffPosition pos) {
        String key = projectId + ":" + pos.baseSha + ".." + pos.headSha;
        Single<List<GitLabDiff>> single = sCompares.get(key);
        if (single == null) {
            single = ServiceFactory.get(GitLabCommitService.class, false)
                    .compareCommits(projectId, pos.baseSha, pos.headSha)
                    .map(ApiHelpers::throwOnFailure)
                    // On its own thread: the threads showing this version share it, so one of
                    // them being scrolled away must not cut it short for the others (#355)
                    .subscribeOn(Schedulers.io())
                    .map(compare -> compare.diffs != null
                            ? compare.diffs : new ArrayList<GitLabDiff>())
                    // A failure isn't kept: asked again the next time (#355)
                    .doOnError(error -> sCompares.remove(key))
                    .cache();
            sCompares.put(key, single);
        }
        return single;
    }

    /** Whether a compared file is the one the thread is on. */
    private static boolean isFileOf(GitLabDiff diff, GitLabComment.DiffPosition pos) {
        return pos.newLine != null
                ? pos.newPath != null && pos.newPath.equals(diff.newPath)
                : pos.oldPath != null && pos.oldPath.equals(diff.oldPath);
    }

    /** The compared file the thread is on, or null when it's unchanged in that version. */
    private static GitLabDiff findDiff(List<GitLabDiff> diffs, GitLabComment.DiffPosition pos) {
        for (GitLabDiff diff : diffs) {
            if (isFileOf(diff, pos) && diff.diff != null) return diff;
        }
        return null;
    }

    private static List<Line> fromDiffs(List<GitLabDiff> diffs,
            GitLabComment.DiffPosition pos) {
        for (GitLabDiff diff : diffs) {
            if (!isFileOf(diff, pos) || diff.diff == null) continue;
            // GitLab's diff lines up to the target; null for its meta lines (#355)
            List<Line> seq = new ArrayList<>();
            int oldNo = 0, newNo = 0;
            for (String raw : diff.diff.split("\n", -1)) {
                if (raw.startsWith("@@")) {
                    java.util.regex.Matcher m = java.util.regex.Pattern
                            .compile("@@ -(\\d+)(?:,\\d+)? \\+(\\d+)").matcher(raw);
                    if (m.find()) {
                        oldNo = Integer.parseInt(m.group(1));
                        newNo = Integer.parseInt(m.group(2));
                    }
                    seq.add(null);
                    continue;
                }
                if (raw.isEmpty()) continue;
                // "\ No newline at end of file" is a meta line on GitLab too
                if (raw.startsWith("\\")) {
                    seq.add(null);
                    continue;
                }
                char type = raw.charAt(0);
                String text = raw.substring(1);
                Line line;
                if (type == '+') line = new Line('+', 0, newNo++, text);
                else if (type == '-') line = new Line('-', oldNo++, 0, text);
                else line = new Line(' ', oldNo++, newNo++, text);
                seq.add(line);
                boolean target = pos.newLine != null
                        ? line.type != '-' && line.newNo == pos.newLine
                        : line.type != '+' && line.oldNo == pos.oldLine;
                if (target) return truncate(seq);
            }
        }
        return new ArrayList<>();
    }

    /**
     * The lines GitLab shows above a thread (DiscussionOnDiff#truncated_diff_lines): the last
     * {@link #TRUNCATED_LINES} of its diff lines up to the thread's line, its meta lines
     * (null here: hunk headers, "\ No newline") counted, and only those after the last of
     * these, so never above the start of the line's hunk (#355).
     */
    private static List<Line> truncate(List<Line> seq) {
        List<Line> out = new ArrayList<>();
        for (Line line : seq.subList(Math.max(0, seq.size() - TRUNCATED_LINES), seq.size())) {
            if (line == null) out.clear();
            else out.add(line);
        }
        return out;
    }

    /**
     * The lines above a thread on a line that no hunk contains, as GitLab unfolds the diff for
     * it (Gitlab::Diff::LinesUnfolder): the line and the {@link #UNFOLD_CONTEXT} lines above
     * it, joined to the changed lines above when no more lines lie between them, else after a
     * hunk header; then truncated as any thread's lines (#368, #355). Empty if they don't fit
     * together.
     */
    private static List<Line> unfold(String diffText, String[] file, int target) {
        // GitLab's diff lines of the hunks above the target; null for its meta lines
        List<Line> seq = new ArrayList<>();
        // The next old and new line numbers; between hunks they differ by a fixed amount
        int[] next = {1, 1};
        for (String raw : diffText.split("\n", -1)) {
            if (raw.startsWith("@@")) {
                java.util.regex.Matcher m = HUNK_HEADER.matcher(raw);
                if (!m.find()) return new ArrayList<>();
                int oldStart = Integer.parseInt(m.group(1));
                int newStart = Integer.parseInt(m.group(3));
                // An empty side ("-12,0") names the line before the change
                if ("0".equals(m.group(2))) oldStart++;
                if ("0".equals(m.group(4))) newStart++;
                // The target's gap ends at the first hunk below it
                if (newStart > target) break;
                seq.add(null);
                next[0] = oldStart;
                next[1] = newStart;
                continue;
            }
            if (seq.isEmpty() || raw.isEmpty()) continue;
            if (raw.startsWith("\\")) {
                seq.add(null);
                continue;
            }
            char type = raw.charAt(0);
            String text = raw.substring(1);
            if (type == '+') seq.add(new Line('+', 0, next[1]++, text));
            else if (type == '-') seq.add(new Line('-', next[0]++, 0, text));
            else seq.add(new Line(' ', next[0]++, next[1]++, text));
        }
        // In a hunk after all (fromDiffs finds those)
        if (target < next[1]) return new ArrayList<>();
        int from = target - UNFOLD_CONTEXT;
        if (from > next[1]) {
            // Lines stay folded between the changes above and these: a hunk header
            seq.add(null);
        } else {
            from = next[1];
        }
        int offset = next[0] - next[1];
        for (int n = from; n <= target; n++) {
            if (n - 1 >= file.length) return new ArrayList<>();
            seq.add(new Line(' ', n + offset, n, file[n - 1]));
        }
        return truncate(seq);
    }

    private static final java.util.regex.Pattern HUNK_HEADER = java.util.regex.Pattern
            .compile("@@ -(\\d+)(?:,(\\d+))? \\+(\\d+)(?:,(\\d+))?");

    /** A file's lines at a version; fails when it can't be read. */
    private static Single<String[]> rawLines(long projectId, String path, String ref) {
        if (path == null || ref == null) {
            return Single.error(new IllegalArgumentException("no file or version"));
        }
        return ServiceFactory.get(GitLabRepositoryService.class, false)
                .getRawFile(projectId, android.net.Uri.encode(path), ref)
                .map(ApiHelpers::throwOnFailure)
                .map(body -> body.string().split("\n", -1));
    }

    private static Single<List<Line>> fromFile(long projectId,
            GitLabComment.DiffPosition pos) {
        boolean isNew = pos.newLine != null;
        String path = isNew ? pos.newPath : pos.oldPath;
        String ref = isNew ? pos.headSha : pos.baseSha;
        int target = isNew ? pos.newLine : (pos.oldLine != null ? pos.oldLine : 0);
        if (path == null || ref == null || target <= 0) return Single.just(new ArrayList<>());
        // The other side's numbers only where the thread gives both (an unchanged line);
        // otherwise that column stays blank (#355)
        boolean bothSides = pos.oldLine != null && pos.newLine != null;
        int offset = bothSides ? pos.oldLine - pos.newLine : 0;
        return rawLines(projectId, path, ref)
                .map(lines -> {
                    // The line and those GitLab unfolds above a line outside the changes
                    List<Line> out = new ArrayList<>();
                    for (int n = Math.max(1, target - UNFOLD_CONTEXT); n <= target && n <= lines.length; n++) {
                        out.add(isNew
                                ? new Line(' ', bothSides ? n + offset : 0, n, lines[n - 1])
                                : new Line(' ', n, 0, lines[n - 1]));
                    }
                    return out;
                })
                .onErrorReturnItem(new ArrayList<>());
    }

    /**
     * Shows the lines in {@code view} (a text view filling a HorizontalScrollView) in the look
     * all code lines with +/- share (DiffLines), as "Suggested change" shows its lines: the old
     * and the new line number, each blank where the line has none on that side, as GitLab
     * shows them (#355); the commented lines highlighted as GitLab web highlights them. From
     * the view's (themed) context, so it follows the app's theme.
     */
    public static void show(TextView view, List<Line> lines, GitLabComment.DiffPosition pos) {
        List<DiffLines.Line> shown = new ArrayList<>(lines.size());
        for (Line line : lines) {
            shown.add(DiffLines.Line.ofText(line.type, line.oldNo, line.newNo, line.text));
        }
        DiffLines.show(view, DiffLines.highlightFrom(shown, DiffLines.highlightStart(shown, pos)));
    }
}
