package com.rekordo.model.core;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import static org.assertj.core.api.Assertions.assertThat;

class ClientPlatformTest {

    @ParameterizedTest
    @CsvSource(
            nullValues = "-",
            delimiter = '|',
            value = {
                // What a client says about itself wins.
                "ios     | okhttp/4.12.0 | true  | IOS",
                "Android | -             | true  | ANDROID",
                "web     | curl/8.0      | false | WEB",
                "toaster | okhttp/4.12.0 | true  | ANDROID",
                // The apps' own requests.
                "- | Rekordo/8 CFNetwork/3826.500.111 Darwin/24.4.0 | true | IOS",
                "- | okhttp/4.12.0                                  | true | ANDROID",
                // An external sign-in, in the browser the app opened.
                "- | Mozilla/5.0 (iPhone; CPU iPhone OS 18_5 like Mac OS X) Safari/604.1 | true | IOS",
                "- | Mozilla/5.0 (Macintosh; Intel Mac OS X 10_15_7) Safari/605.1.15     | true | IOS",
                "- | Mozilla/5.0 (Linux; Android 16; SM-S711W) Chrome/159.0 Mobile       | true | ANDROID",
                // The website, on a phone as much as on a computer.
                "- | Mozilla/5.0 (iPhone; CPU iPhone OS 18_5 like Mac OS X) Safari/604.1 | false | WEB",
                "- | Mozilla/5.0 (Windows NT 10.0; Win64; x64) Chrome/159.0              | false | WEB",
                // Nothing a real client sends.
                "- | python-requests/2.32 | false | -",
                "- | python-requests/2.32 | true  | -",
                "- | -                    | false | -",
            })
    void readsThePlatform(String declared, String userAgent, boolean fromNative, ClientPlatform expected) {
        assertThat(ClientPlatform.detect(declared, userAgent, fromNative)).isEqualTo(expected);
    }
}
