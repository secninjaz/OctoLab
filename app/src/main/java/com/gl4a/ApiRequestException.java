package com.gl4a;

import android.text.TextUtils;

import com.squareup.moshi.Json;
import com.squareup.moshi.Moshi;

import java.io.IOException;
import java.util.List;
import java.util.Locale;

import retrofit2.Response;

public class ApiRequestException extends RuntimeException {
    private static final long serialVersionUID = -4331443972707730572L;

    /**
     * Minimal representation of a GitLab API error body.
     * GitLab returns errors as {"message": "...", "error": "..."} or
     * {"error": "...", "error_description": "..."}; its message can also be an object or a list,
     * e.g. {"message": {"error": "…"}} when rate limited or {"message": {"title": ["…"]}} for
     * invalid fields, so each is read as whatever it is and turned into text (#294).
     */
    public static class ErrorBody {
        @Json(name = "message") public Object message;
        @Json(name = "error") public Object error;
        @Json(name = "error_description") public Object errorDescription;
        @Json(name = "errors") public Object errors;

        public String message() { return text(message); }
        public List<String> errors() {
            List<String> result = new java.util.ArrayList<>();
            if (errors instanceof List) {
                for (Object item : (List<?>) errors) {
                    String text = text(item);
                    if (!TextUtils.isEmpty(text)) result.add(text);
                }
            } else {
                String text = text(errors);
                if (!TextUtils.isEmpty(text)) result.add(text);
            }
            return result;
        }
    }

    /** GitLab's message as text: as is, a list's items, an object's "field: …" entries. */
    static String text(Object value) {
        if (value == null) return null;
        if (value instanceof String) return (String) value;
        if (value instanceof List) {
            List<String> parts = new java.util.ArrayList<>();
            for (Object item : (List<?>) value) {
                String text = text(item);
                if (!TextUtils.isEmpty(text)) parts.add(text);
            }
            return TextUtils.join(", ", parts);
        }
        if (value instanceof java.util.Map) {
            List<String> parts = new java.util.ArrayList<>();
            for (java.util.Map.Entry<?, ?> entry : ((java.util.Map<?, ?>) value).entrySet()) {
                String text = text(entry.getValue());
                if (TextUtils.isEmpty(text)) continue;
                // {"error": "…"} reads as its text; a field's errors as "field: …"
                String key = String.valueOf(entry.getKey());
                parts.add("error".equals(key) || "message".equals(key) ? text : key + ": " + text);
            }
            return TextUtils.join("; ", parts);
        }
        if (value instanceof Double && ((Double) value) == Math.rint((Double) value)) {
            return String.valueOf(((Double) value).longValue());
        }
        return String.valueOf(value);
    }

    private static final Moshi MOSHI = new Moshi.Builder().build();

    private final ErrorBody mErrorBody;
    private final int mStatus;
    // GitLab's Retry-After, in seconds; null when it gave none (#350)
    private final Long mRetryAfterSeconds;

    /**
     * GitLab's Retry-After on an answer, in seconds, as a number; null when there is none
     * (#322, #350).
     */
    public static Long retryAfterSeconds(Response<?> response) {
        return retryAfterSeconds(response.headers().get("Retry-After"));
    }

    /** {@link #retryAfterSeconds(Response)} from the header itself, e.g. for OkHttp answers. */
    public static Long retryAfterSeconds(String header) {
        try {
            if (header != null) return Long.parseLong(header.trim());
        } catch (NumberFormatException ignored) {
        }
        return null;
    }

    public ApiRequestException(Response response) {
        mStatus = response.code();
        mRetryAfterSeconds = retryAfterSeconds(response);

        ErrorBody parsed = null;
        try {
            if (response.errorBody() != null) {
                parsed = MOSHI.adapter(ErrorBody.class)
                        .fromJson(response.errorBody().source());
            }
        } catch (IOException | RuntimeException e) {
            // ignored — leave parsed null: an error answer that can't be read is still the
            // error it says it is (its status), not a failure to read GitLab's answer (#294)
        }
        mErrorBody = parsed;
    }

    /**
     * GitLab refused a GraphQL request: it answers 200 with its reasons as "errors", so they're
     * shown as a REST refusal's are, as GitLab's reason (#348, #156).
     */
    public ApiRequestException(String gitLabReason) {
        mStatus = 422;
        mRetryAfterSeconds = null;
        ErrorBody body = new ErrorBody();
        body.message = gitLabReason;
        mErrorBody = body;
    }

    public int getStatus() {
        return mStatus;
    }

    /** GitLab's "too many requests": a rate limit, e.g. on searches (#294). */
    public boolean isRateLimited() {
        return mStatus == 429;
    }

    /** How long GitLab asks to wait before asking again, in seconds; null when it didn't say. */
    public Long getRetryAfterSeconds() {
        return mRetryAfterSeconds;
    }

    /**
     * Returns the parsed error body, or null if the response body could not be parsed.
     */
    public ErrorBody getResponse() {
        return mErrorBody;
    }

    /**
     * GitLab's own reason for refusing a request, as it words it (e.g. "Label already exists"),
     * when it gave one and it's about the request itself (4xx); null otherwise. Signing-in
     * problems (401) and "too many requests" (429) have their own messages.
     */
    @androidx.annotation.Nullable
    public String getGitLabReason() {
        if (mErrorBody == null || mStatus < 400 || mStatus >= 500
                || mStatus == 401 || mStatus == 429) {
            return null;
        }
        String message = mErrorBody.message();
        if (TextUtils.isEmpty(message)) message = text(mErrorBody.error);
        List<String> fieldErrors = mErrorBody.errors();
        if (fieldErrors != null && !fieldErrors.isEmpty()) {
            String fields = TextUtils.join(", ", fieldErrors);
            return TextUtils.isEmpty(message) ? fields : message + ": " + fields;
        }
        return TextUtils.isEmpty(message) ? null : message;
    }

    @Override
    public String getMessage() {
        if (mErrorBody == null) {
            return "HTTP status " + mStatus;
        }

        String message = mErrorBody.message();
        if (TextUtils.isEmpty(message)) message = text(mErrorBody.error);
        List<String> fieldErrors = mErrorBody.errors();

        if (!TextUtils.isEmpty(message) && fieldErrors != null && !fieldErrors.isEmpty()) {
            return String.format(Locale.US, "%1$s (%2$d) [%3$s]",
                    message, mStatus, TextUtils.join(", ", fieldErrors));
        } else if (!TextUtils.isEmpty(message)) {
            return String.format(Locale.US, "%1$s (%2$d)", message, mStatus);
        } else {
            return "HTTP status " + mStatus;
        }
    }
}
