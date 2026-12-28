package com.rekordo.model.core;

import java.util.Locale;

/**
 * What a request came from.
 *
 * <p>Good enough to count with and nothing more: every input here is the client's own word,
 * so no decision about access may rest on it.
 */
public enum ClientPlatform {
    IOS,
    ANDROID,
    WEB;

    /** Sent by clients that say what they are. The user agent answers for those that do not. */
    public static final String HEADER = "X-Client";

    /**
     * @param declared   the {@link #HEADER} value, if any
     * @param userAgent  the User-Agent, if any
     * @param fromNative whether one of the phone apps is behind this request. An external
     *                   sign-in runs in the phone's browser, whose user agent alone would
     *                   read as the website
     * @return null when nothing recognisable was sent, which a real client never does
     */
    public static ClientPlatform detect(String declared, String userAgent, boolean fromNative) {
        if (declared != null) {
            switch (declared.trim().toLowerCase(Locale.ROOT)) {
                case "ios":
                    return IOS;
                case "android":
                    return ANDROID;
                case "web":
                    return WEB;
                default:
                    break;
            }
        }
        String agent = userAgent == null ? "" : userAgent.toLowerCase(Locale.ROOT);
        // The HTTP stacks the two apps use, which name themselves rather than a browser.
        if (agent.contains("cfnetwork")) {
            return IOS;
        }
        if (agent.contains("okhttp")) {
            return ANDROID;
        }
        if (!fromNative) {
            return agent.startsWith("mozilla/") ? WEB : null;
        }
        if (agent.contains("android")) {
            return ANDROID;
        }
        // An iPad's browser calls itself a Mac.
        return agent.contains("iphone") || agent.contains("ipad") || agent.contains("macintosh") ? IOS : null;
    }
}
