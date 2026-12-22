package com.gl4a.utils;

import android.content.Context;
import android.graphics.Color;
import android.graphics.Typeface;
import android.net.Uri;
import android.text.SpannableStringBuilder;
import android.text.TextUtils;
import android.text.style.StyleSpan;
import android.util.Pair;

import com.gl4a.ApiRequestException;
import com.gl4a.R;
import com.gl4a.gitlab.model.GitLabCommit;
import com.gl4a.gitlab.model.GitLabIssue;
import com.gl4a.gitlab.model.GitLabLabel;
import com.gl4a.gitlab.model.GitLabPage;
import com.gl4a.gitlab.model.GitLabProject;
import com.gl4a.gitlab.model.GitLabUser;

import java.net.HttpURLConnection;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Optional;
import java.util.function.Function;

import io.reactivex.Observable;
import io.reactivex.Single;
import io.reactivex.functions.Predicate;
import io.reactivex.subjects.BehaviorSubject;
import okhttp3.Headers;
import retrofit2.Response;

public class ApiHelpers {

    public interface IssueState {
        String OPEN = "opened";
        String CLOSED = "closed";
        String MERGED = "merged";
    }

    public static String getAuthorName(Context context, GitLabCommit commit) {
        if (!TextUtils.isEmpty(commit.authorName)) {
            return commit.authorName;
        }
        GitLabUser author = commit.author();
        if (author != null && !TextUtils.isEmpty(author.login())) {
            return author.login();
        }
        return context.getString(R.string.unknown);
    }

    public static boolean authorEqualsCommitter(GitLabCommit commit) {
        if (!TextUtils.isEmpty(commit.authorEmail) && !TextUtils.isEmpty(commit.committerEmail)) {
            return TextUtils.equals(commit.authorEmail, commit.committerEmail);
        }
        return TextUtils.equals(commit.authorName, commit.committerName);
    }

    public static String getUserLogin(Context context, GitLabUser user) {
        if (user != null && user.login() != null) {
            return user.login();
        }
        return context.getString(R.string.deleted);
    }

    /**
     * The name to show for a user: the display name, like GitLab web, or the username if
     * there's none (#195). Use {@link #getUserLogin} where the username itself is needed,
     * e.g. for @mentions or URLs.
     */
    public static String getUserDisplayName(Context context, GitLabUser user) {
        if (user != null && !TextUtils.isEmpty(user.name) && !user.name.matches("\\*+")) {
            return user.name;
        }
        return getUserLogin(context, user);
    }

    /**
     * "@username" as the app shows usernames everywhere: in fixed-width text. The one place
     * that style is defined; anything that displays a username should use this (#231). Not for
     * text the user types, e.g. inserted @mentions ({@link StringUtils#formatMention}).
     */
    public static SpannableStringBuilder formatUsername(String login) {
        SpannableStringBuilder at = new SpannableStringBuilder("@").append(login);
        at.setSpan(AppFonts.monospaceSpan(), 0, at.length(), 0);
        return at;
    }

    /**
     * True if {@code name} can be shown next to the username: set and not masked. Shown even
     * when it equals the username, as GitLab does (#231).
     */
    private static boolean hasUsableName(String name, String login) {
        return !TextUtils.isEmpty(name) && !name.matches("\\*+");
    }

    /**
     * An account as GitLab shows it: the display name, with "@username" on a smaller second
     * line; just "@username" without a usable name (#225).
     */
    public static CharSequence formatAccountLabel(String name, String login) {
        if (!hasUsableName(name, login)) return formatUsername(login);
        SpannableStringBuilder label = new SpannableStringBuilder(name).append("\n");
        int start = label.length();
        label.append(formatUsername(login));
        label.setSpan(new android.text.style.RelativeSizeSpan(0.85f), start, label.length(), 0);
        return label;
    }

    /** "Name  @username" on one line, e.g. in the drawer's account list (#231). */
    public static CharSequence formatAccountLine(String name, String login) {
        if (!hasUsableName(name, login)) return formatUsername(login);
        SpannableStringBuilder line = new SpannableStringBuilder(name).append("  ");
        int start = line.length();
        line.append(formatUsername(login));
        line.setSpan(new android.text.style.RelativeSizeSpan(0.85f), start, line.length(), 0);
        return line;
    }

    public static SpannableStringBuilder getUserNameWithType(Context context, GitLabUser user) {
        return getUserNameWithType(context, user, false);
    }

    public static SpannableStringBuilder getUserNameWithType(Context context, GitLabUser user,
            boolean boldifyLogin) {
        final SpannableStringBuilder builder =
                new SpannableStringBuilder(getUserDisplayName(context, user));
        if (boldifyLogin) {
            builder.setSpan(new StyleSpan(Typeface.BOLD), 0, builder.length(), 0);
        }
        // GitLab does not have bot/mannequin user type distinctions; return login only
        return builder;
    }

    /**
     * "Jay B @jayb", like an author on GitLab web (desktop): the display name, then the
     * username in smaller, faded, fixed-width text (#194). Just the username if the user has
     * no display name.
     */
    public static SpannableStringBuilder getUserNameWithLogin(Context context, GitLabUser user) {
        if (user == null || !hasUsableName(user.name, user.username)) {
            return new SpannableStringBuilder(getUserLogin(context, user));
        }
        SpannableStringBuilder builder = new SpannableStringBuilder(user.name);
        if (!TextUtils.isEmpty(user.username)) {
            builder.append("  ");
            int start = builder.length();
            builder.append(formatUsername(user.username));
            int end = builder.length();
            builder.setSpan(new android.text.style.RelativeSizeSpan(0.85f), start, end, 0);
            builder.setSpan(new android.text.style.ForegroundColorSpan(
                    UiUtils.resolveColor(context, android.R.attr.textColorSecondary)),
                    start, end, 0);
        }
        return builder;
    }

    /**
     * THE project GitLab formats an item's Markdown against ({@code project} of the markdown
     * API, for its #N, !N and commit references), from the screen showing it (#378): the
     * project in the item's web address, its current path (an old owner/repo, e.g. of a moved
     * project, answers 404 there, #199), else owner/repo; null for a group's item, which has
     * no project. Never the project of another screen.
     */
    @androidx.annotation.Nullable
    public static String markdownProjectPath(@androidx.annotation.Nullable String webUrl,
            @androidx.annotation.Nullable String owner,
            @androidx.annotation.Nullable String repo) {
        if (webUrl != null) {
            // A group's page (an epic, #312) has no project to render against
            List<String> segments = android.net.Uri.parse(webUrl).getPathSegments();
            if (!segments.isEmpty() && "groups".equals(segments.get(0))) {
                return null;
            }
            String[] project = projectFromWebUrl(webUrl);
            if (project != null) {
                return project[0] + "/" + project[1];
            }
        }
        if (!TextUtils.isEmpty(owner) && !TextUtils.isEmpty(repo)) {
            return owner + "/" + repo;
        }
        return null;
    }

    /**
     * The project's current {owner, repo} from an issue's or MR's web URL
     * (https://host/group/sub/repo/-/issues/1 → {"group/sub", "repo"}), or null. GitLab keeps
     * web URLs current, so a project moved since a link was written shows its new path (#205).
     */
    @androidx.annotation.Nullable
    public static String[] projectFromWebUrl(String webUrl) {
        return projectFromWebUrl(webUrl, accountServer());
    }

    /**
     * {@link #projectFromWebUrl(String)} for an account on {@code server} (its address as
     * signed in, e.g. "https://host/gitlab" for a GitLab under a relative URL root): the
     * server's own path is left out, as it is no part of the project's path (#372). An
     * address on another host, or a server at its host's root, is read as before. A path
     * without a host ("/gitlab/group/project/-/pipelines/12", GitLab's paths) is the
     * server's own.
     */
    @androidx.annotation.Nullable
    static String[] projectFromWebUrl(String webUrl, @androidx.annotation.Nullable String server) {
        if (webUrl == null) {
            return null;
        }
        android.net.Uri uri = android.net.Uri.parse(webUrl);
        List<String> segments = uri.getPathSegments();
        int root = serverRootSegments(uri, segments, server);
        segments = segments.subList(root, segments.size());
        int dash = segments.indexOf("-");
        if (dash < 2) {
            return null;
        }
        return new String[] { TextUtils.join("/", segments.subList(0, dash - 1)),
                segments.get(dash - 1) };
    }

    /**
     * How many of an address's first path segments are the server's own relative URL root:
     * 0 for a server at its host's root, an address on another host, or one that doesn't
     * start with the root.
     */
    static int serverRootSegments(android.net.Uri uri, List<String> segments,
            @androidx.annotation.Nullable String server) {
        if (server == null) return 0;
        android.net.Uri base = android.net.Uri.parse(server);
        List<String> root = base.getPathSegments();
        if (root.isEmpty() || segments.size() <= root.size()) return 0;
        String host = uri.getHost();
        if (host != null && (!host.equalsIgnoreCase(base.getHost())
                || uri.getPort() != base.getPort())) {
            return 0;
        }
        for (int i = 0; i < root.size(); i++) {
            if (!root.get(i).equals(segments.get(i))) return 0;
        }
        return root.size();
    }

    /** The account's server for the work on this thread; null where there's no app (tests). */
    @androidx.annotation.Nullable
    private static String accountServer() {
        try {
            return com.gl4a.Gl4Application.get() != null
                    ? com.gl4a.ServiceFactory.currentServer() : null;
        } catch (RuntimeException e) {
            return null;
        }
    }

    public static String formatRepoName(Context context, GitLabProject project) {
        if (project == null) return context.getString(R.string.deleted);
        // Prefer nameWithNamespace (e.g. "TestG / OctoLab" → "TestG/OctoLab") for proper
        // capitalisation; fall back to pathWithNamespace (lowercase), then name, then path.
        if (!TextUtils.isEmpty(project.nameWithNamespace))
            return project.nameWithNamespace.replace(" / ", "/").replace(" /", "/").replace("/ ", "/");
        if (!TextUtils.isEmpty(project.pathWithNamespace)) return project.pathWithNamespace;
        if (!TextUtils.isEmpty(project.name)) return project.name;
        if (!TextUtils.isEmpty(project.path)) return project.path;
        return context.getString(R.string.deleted);
    }

    public static int colorForLabel(GitLabLabel label) {
        return parseGitLabColor(label.color());
    }

    private static final int FALLBACK_LABEL_COLOR = 0xFFEEEEEE;

    /**
     * Parses a colour as GitLab stores it, never throwing (#185): with or without '#', CSS
     * shorthand #rgb/#rgba (e.g. "#efe" on fdroid/fdroidclient) expanded, anything else
     * Color.parseColor() rejects falls back to neutral grey instead of crashing the list.
     */
    public static int parseGitLabColor(String value) {
        if (value == null) return FALLBACK_LABEL_COLOR;
        String color = value.trim();
        if (color.isEmpty()) return FALLBACK_LABEL_COLOR;
        if (!color.startsWith("#") && color.matches("[0-9A-Fa-f]{3,8}")) color = "#" + color;
        if (color.matches("#[0-9A-Fa-f]{3,4}")) {
            StringBuilder expanded = new StringBuilder("#");
            for (int i = 1; i < color.length(); i++) {
                expanded.append(color.charAt(i)).append(color.charAt(i));
            }
            color = expanded.toString();
            if (color.length() == 9) {
                // CSS #rrggbbaa -> Android #aarrggbb
                color = "#" + color.substring(7) + color.substring(1, 7);
            }
        }
        try {
            return Color.parseColor(color);
        } catch (IllegalArgumentException e) {
            return FALLBACK_LABEL_COLOR;
        }
    }

    public static boolean loginEquals(GitLabUser user, String login) {
        if (user == null) {
            return false;
        }
        return loginEquals(user.login(), login);
    }

    public static boolean loginEquals(String user, String login) {
        return user != null && user.equalsIgnoreCase(login);
    }

    public static Uri normalizeUri(Uri uri) {
        if (uri == null || uri.getAuthority() == null) {
            return uri;
        }

        // Only normalize API links
        if (!uri.getPath().contains("/api/v4/") && !uri.getAuthority().contains("api.")) {
            return uri;
        }

        String path = uri.getPath()
                .replace("/api/v4/", "/")
                .replace("projects/", "")
                .replace("commits/", "commit/")
                .replace("merge_requests/", "merge_requests/");

        String authority = uri.getAuthority()
                .replace("api.", "");

        return uri.buildUpon()
                .path(path)
                .authority(authority)
                .build();
    }

    /**
     * Extracts the namespace (owner) and project path from a GitLabIssue's web URL.
     * GitLab issue web URLs follow the pattern: https://gitlab.com/namespace/project/-/issues/IID
     */
    public static Pair<String, String> extractRepoOwnerAndNameFromIssue(GitLabIssue issue) {
        String url = issue.webUrl;
        if (url != null) {
            // Strip trailing /-/issues/... to get namespace/project
            int issueIdx = url.indexOf("/-/issues");
            if (issueIdx > 0) {
                String path = url.substring(0, issueIdx);
                int lastSlash = path.lastIndexOf('/');
                if (lastSlash > 0) {
                    String projectName = path.substring(lastSlash + 1);
                    String remainder = path.substring(0, lastSlash);
                    int secondSlash = remainder.lastIndexOf('/');
                    if (secondSlash >= 0) {
                        String namespace = remainder.substring(secondSlash + 1);
                        return Pair.create(namespace, projectName);
                    }
                }
            }
        }
        // Fallback: use project path directly if available
        return Pair.create("", "");
    }

    private final static char[] HEX_CHARS = "0123456789abcdef".toCharArray();

    public static String sha256Of(String input) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            byte[] messageDigest = digest.digest(input.getBytes());
            char[] hexChars = new char[messageDigest.length * 2];
            for (int i = 0; i < messageDigest.length; i++) {
                int b = messageDigest[i] & 0xFF;
                hexChars[i * 2] = HEX_CHARS[b >>> 4];
                hexChars[i * 2 + 1] = HEX_CHARS[b & 0x0F];
            }
            return new String(hexChars);
        } catch (NoSuchAlgorithmException e) {
            e.printStackTrace();
        }
        return "";
    }

    /**
     * A reaction added over REST, as GitLab answered it; when GitLab refuses it, its refusal,
     * with its reason for the reaction bar to show (#378). One that's there already ("Name has
     * already been taken", 404 or 422) is what was asked for: the viewer's, as GraphQL's
     * answer to the same counts (GraphQLReactions.refusals), with no message, as in 1.6.6.
     */
    public static com.gl4a.gitlab.model.GitLabReaction reactionAdded(
            Response<com.gl4a.gitlab.model.GitLabAwardEmoji> response, String name)
            throws ApiRequestException {
        if (!response.isSuccessful() || response.body() == null) {
            ApiRequestException refusal = new ApiRequestException(response);
            if (isAlreadyTaken(response.code(), refusal.getGitLabReason())) {
                com.gl4a.gitlab.model.GitLabReaction mine =
                        new com.gl4a.gitlab.model.GitLabReaction();
                mine.name = name;
                mine.user = GitLabUser.create(Accounts.myUsername(), 0);
                // No ID in GitLab's answer: kept by its emoji until RestReactions finds it
                mine.id = GraphQLReactions.idFor(name, mine.user, Accounts.myUsername());
                return mine;
            }
            throw refusal;
        }
        com.gl4a.gitlab.model.GitLabAwardEmoji emoji = response.body();
        com.gl4a.gitlab.model.GitLabReaction reaction = new com.gl4a.gitlab.model.GitLabReaction();
        reaction.id = emoji.id;
        reaction.name = emoji.name;
        reaction.user = emoji.user;
        return reaction;
    }

    /** GitLab's answer that a reaction is there already: 404 or 422, "already been taken". */
    static boolean isAlreadyTaken(int code, @androidx.annotation.Nullable String reason) {
        return (code == HttpURLConnection.HTTP_NOT_FOUND || code == 422) && reason != null
                && reason.contains("already been taken");
    }

    /**
     * A reaction removed over REST: done, also when it's gone already (404, as before); when
     * GitLab refuses it, its refusal with its reason, so the reaction bar keeps it (#378).
     */
    public static Boolean reactionRemoved(Response<?> response) throws ApiRequestException {
        if (response.isSuccessful() || response.code() == HttpURLConnection.HTTP_NOT_FOUND) {
            return true;
        }
        throw new ApiRequestException(response);
    }

    public static <T> T throwOnFailure(Response<T> response) throws ApiRequestException {
        if (!response.isSuccessful()) {
            throw new ApiRequestException(response);
        }
        return response.body();
    }

    public static boolean mapToTrueOnSuccess(Response<Void> response) throws ApiRequestException {
        if (!response.isSuccessful()) {
            throw new ApiRequestException(response);
        }
        return true;
    }

    public static Boolean mapToBooleanOrThrowOnFailure(Response<Void> response)
            throws ApiRequestException {
        if (response.isSuccessful()) {
            return true;
        } else if (response.code() == HttpURLConnection.HTTP_NOT_FOUND) {
            return false;
        }
        throw new ApiRequestException(response);
    }

    /**
     * Converts a Retrofit Response<List<T>> into a GitLabPage<T> by reading the
     * GitLab pagination response headers (X-Page, X-Next-Page, X-Total-Pages, X-Total).
     * Services that return Single<Response<List<T>>> should call this in their loadPage()
     * mapping block so that PagedDataBaseFragment.load() can properly iterate pages.
     */
    public static <T> GitLabPage<T> toPage(Response<List<T>> response) {
        List<T> items = response.body() != null ? response.body() : Collections.emptyList();
        Headers headers = response.headers();
        int currentPage = parseIntHeader(headers, "X-Page", 1);
        int nextPage = parseIntHeader(headers, "X-Next-Page", 0);
        int totalPages = parseIntHeader(headers, "X-Total-Pages", 1);
        int totalItems = parseIntHeader(headers, "X-Total", items.size());
        return new GitLabPage<>(items, currentPage, nextPage, totalPages, totalItems);
    }

    private static int parseIntHeader(Headers h, String name, int defaultVal) {
        String val = h.get(name);
        if (val == null || val.isEmpty()) return defaultVal;
        try { return Integer.parseInt(val.trim()); } catch (NumberFormatException e) { return defaultVal; }
    }

    /**
     * A no-op GitLabPage with no items and no pagination metadata.
     */
    public static class DummyPage<T> extends GitLabPage<T> {
        public DummyPage() {
            super(new ArrayList<>(), 1, 0, 1, 0);
        }
    }

    /**
     * Adapts a source GitLabPage<U> to a GitLabPage<D> by mapping each item.
     */
    public static class PageAdapter<U, D> extends GitLabPage<D> {
        public PageAdapter(GitLabPage<U> page, Function<U, D> mapper) {
            super(mapItems(page.items(), mapper),
                    page.currentPage(),
                    page.nextPage(),
                    page.totalPages(),
                    page.totalItems());
        }

        private static <U, D> List<D> mapItems(List<U> items, Function<U, D> mapper) {
            if (items == null) return new ArrayList<>();
            List<D> result = new ArrayList<>(items.size());
            for (U item : items) {
                result.add(mapper.apply(item));
            }
            return result;
        }
    }

    /**
     * Every item of a paged GitLab list, page by page as GitLab's next-page header says
     * (#269). {@code pageCall} gives one page of up to 100 for a page number.
     */
    public static <T> Single<List<T>> allPages(
            java.util.function.IntFunction<Single<Response<List<T>>>> pageCall) {
        return PageIterator.<T>toSingle(page -> pageCall.apply((int) page)
                .map(response -> {
                    if (!response.isSuccessful() || response.body() == null) {
                        return Response.<GitLabPage<T>>error(response.errorBody(),
                                response.raw());
                    }
                    return Response.success(toPage(response));
                }));
    }

    public static class PageIterator<T> {
        public interface PageProducer<T> {
            Single<Response<GitLabPage<T>>> getPage(long page);
        }

        public static <T> Single<List<T>> toSingle(PageProducer<T> producer) {
            BehaviorSubject<Optional<Integer>> pageControl =
                    BehaviorSubject.createDefault(Optional.of(1));
            return pageControl
                    .concatMap(page -> {
                        if (!page.isPresent()) {
                            return Observable.<List<T>>empty()
                                    .doOnComplete(() -> pageControl.onComplete());
                        }
                        return producer.getPage(page.get())
                                .toObservable()
                                .compose(PageIterator::evaluateError)
                                .doOnNext(resultPage -> {
                                    Integer nextPage = resultPage.next();
                                    pageControl.onNext(nextPage != null && nextPage > 0
                                            ? Optional.of(nextPage) : Optional.empty());
                                })
                                .map(responsePage -> responsePage.items());
                    })
                    .toList()
                    .map(lists -> {
                        List<T> result = new ArrayList<>();
                        for (List<T> l : lists) {
                            result.addAll(l);
                        }
                        return result;
                    });
        }

        public static <T> Single<Optional<T>> first(PageProducer<T> producer,
                Predicate<T> predicate) {
            BehaviorSubject<Optional<Integer>> pageControl =
                    BehaviorSubject.createDefault(Optional.of(1));
            return pageControl
                    .concatMap(page -> {
                        if (!page.isPresent()) {
                            return Observable.<Optional<T>>empty()
                                    .doOnComplete(() -> pageControl.onComplete());
                        }
                        return producer.getPage(page.get())
                                .toObservable()
                                .compose(PageIterator::evaluateError)
                                .map(resultPage -> {
                                    for (T item : resultPage.items()) {
                                        if (predicate.test(item)) {
                                            return Pair.create(item, (Integer) null);
                                        }
                                    }
                                    Integer nextPage = resultPage.next();
                                    return Pair.create((T) null,
                                            nextPage != null && nextPage > 0 ? nextPage : null);
                                })
                                .doOnNext(resultOrNextPage ->
                                        pageControl.onNext(
                                                Optional.ofNullable(resultOrNextPage.second)))
                                .map(resultOrNextPage ->
                                        Optional.ofNullable(resultOrNextPage.first));
                    })
                    .filter(opt -> opt.isPresent())
                    .first(Optional.empty());
        }

        private static <T> Observable<GitLabPage<T>> evaluateError(
                Observable<Response<GitLabPage<T>>> upstream) {
            return upstream.map(response -> {
                throwOnFailure(response);
                return response.body();
            });
        }
    }
}
