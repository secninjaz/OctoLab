package com.gl4a.utils;

import java.net.URI;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;

/**
 * The plain rules behind {@link Accounts} and the account list (#374), without Android so they
 * can be tested alone. An account is known by its key; GitLab user ids are only unique on one
 * server, so they never stand for an account.
 */
public final class AccountKeys {
    private AccountKeys() {
    }

    /**
     * The account keys in the order the account list shows them: by GitLab user id, as before,
     * then by key, so accounts with the same id on different servers are all there. Keys
     * without a known user id are left out, as before.
     */
    public static List<String> ordered(Map<String, Long> userIdByKey) {
        List<String> keys = new ArrayList<>();
        for (Map.Entry<String, Long> entry : userIdByKey.entrySet()) {
            Long id = entry.getValue();
            if (entry.getKey() != null && id != null && id > 0) {
                keys.add(entry.getKey());
            }
        }
        Collections.sort(keys, (a, b) -> {
            int byId = Long.compare(userIdByKey.get(a), userIdByKey.get(b));
            return byId != 0 ? byId : a.compareTo(b);
        });
        return keys;
    }

    /**
     * Whether a GitLab user, by its web address, is on the server at {@code instanceUrl}.
     * When either doesn't name a host, it can't be told, and the user is taken to be there.
     */
    public static boolean onServer(String userWebUrl, String instanceUrl) {
        String userHost = host(userWebUrl);
        String instanceHost = host(instanceUrl);
        return userHost == null || instanceHost == null || userHost.equalsIgnoreCase(instanceHost);
    }

    /** The host of {@code url}, or null. */
    static String host(String url) {
        if (url == null || url.trim().isEmpty()) return null;
        try {
            String host = new URI(url.trim()).getHost();
            return host == null || host.isEmpty() ? null : host;
        } catch (Exception e) {
            return null;
        }
    }
}
