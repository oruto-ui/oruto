package org.glavo.oruto.example.android;

import org.glavo.oruto.android.OrutoActivity;

/// Launcher Activity hosting the portable Oruto Android demo application.
public final class OrutoDemoActivity extends OrutoActivity {
    @Override
    protected String appArguments() {
        return "--platform=android\n--backend=auto";
    }
}
