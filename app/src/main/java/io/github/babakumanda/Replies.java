package io.github.babakumanda;

import org.json.JSONException;
import org.json.JSONObject;

/** Stable bridge error codes. The UI localizes them without exposing exceptions or URLs. */
final class Replies {
    private Replies() {}

    static JSONObject success() throws JSONException {
        return new JSONObject().put("ok", true);
    }

    static JSONObject error(String code) {
        String text;
        switch (code) {
            case "wifi": text = "Connect to the same Wi-Fi network as your TV."; break;
            case "invalid": text = "Select a valid TV on this Wi-Fi network."; break;
            case "offline": text = "The TV did not respond."; break;
            case "unsupported": text = "This feature is not available on the selected TV."; break;
            case "busy": text = "Please wait for the previous action to finish."; break;
            case "url": text = "Choose a public URL without passwords or access tokens."; break;
            default: text = "The request could not be completed."; break;
        }
        try {
            return new JSONObject().put("ok", false).put("code", code).put("error", text);
        } catch (JSONException impossible) {
            throw new IllegalStateException(impossible);
        }
    }
}
