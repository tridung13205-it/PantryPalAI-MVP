package vn.edu.pantrypal;

import android.app.Application;

import com.google.firebase.FirebaseApp;

public final class PantryPalApplication extends Application {
    @Override
    public void onCreate() {
        super.onCreate();
        if (!FirebaseApp.getApps(this).isEmpty()) {
            AppCheckInstaller.install();
        }
    }
}
