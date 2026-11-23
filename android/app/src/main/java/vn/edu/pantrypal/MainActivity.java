package vn.edu.pantrypal;

import android.os.Bundle;
import android.view.View;

import androidx.appcompat.app.AppCompatActivity;

import com.google.firebase.FirebaseApp;
import com.google.firebase.auth.FirebaseAuth;

import vn.edu.pantrypal.data.auth.AuthRepository;
import vn.edu.pantrypal.data.auth.FirebaseAuthRepository;
import vn.edu.pantrypal.data.auth.SessionManager;
import vn.edu.pantrypal.data.auth.SessionSnapshot;
import vn.edu.pantrypal.databinding.ActivityMainBinding;

public final class MainActivity extends AppCompatActivity {
    private ActivityMainBinding binding;
    private AuthRepository authRepository;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        binding = ActivityMainBinding.inflate(getLayoutInflater());
        setContentView(binding.getRoot());

        if (FirebaseApp.getApps(this).isEmpty()) {
            binding.statusText.setText(R.string.auth_config_required);
            setAuthActionsEnabled(false);
            return;
        }

        authRepository = new FirebaseAuthRepository(
                FirebaseAuth.getInstance(), new SessionManager());
        bindActions();
        authRepository.restoreSession().ifPresentOrElse(
                this::renderSession, this::renderSignedOut);
    }

    private void bindActions() {
        binding.signInButton.setOnClickListener(view -> signIn());
        binding.registerButton.setOnClickListener(view -> register());
        binding.resetButton.setOnClickListener(view -> resetPassword());
        binding.resendVerificationButton.setOnClickListener(view -> resendVerification());
        binding.signOutButton.setOnClickListener(view -> {
            authRepository.signOut();
            binding.passwordInput.setText("");
            renderSignedOut();
        });
    }

    private void signIn() {
        Credentials credentials = credentials();
        if (credentials == null) {
            return;
        }
        setBusy(true);
        authRepository.signIn(credentials.email(), credentials.password(), sessionCallback());
    }

    private void register() {
        Credentials credentials = credentials();
        if (credentials == null) {
            return;
        }
        String confirmation = binding.passwordConfirmationInput.getText().toString();
        if (!credentials.password().equals(confirmation)) {
            binding.passwordConfirmationInput.setError(
                    getString(R.string.auth_password_mismatch));
            return;
        }
        setBusy(true);
        authRepository.register(credentials.email(), credentials.password(), sessionCallback());
    }

    private void resetPassword() {
        String email = binding.emailInput.getText().toString().trim();
        if (email.isEmpty()) {
            binding.emailInput.setError(getString(R.string.auth_email));
            return;
        }
        setBusy(true);
        authRepository.sendPasswordReset(email, messageCallback(R.string.auth_reset_sent));
    }

    private void resendVerification() {
        setBusy(true);
        authRepository.resendVerification(messageCallback(R.string.auth_verification_sent));
    }

    private AuthRepository.Callback<SessionSnapshot> sessionCallback() {
        return new AuthRepository.Callback<>() {
            @Override
            public void onSuccess(SessionSnapshot session) {
                if (binding == null) {
                    return;
                }
                setBusy(false);
                binding.passwordInput.setText("");
                renderSession(session);
            }

            @Override
            public void onError(AuthRepository.AuthFailure failure) {
                if (binding == null) {
                    return;
                }
                renderError(failure);
            }
        };
    }

    private AuthRepository.Callback<Void> messageCallback(int successMessage) {
        return new AuthRepository.Callback<>() {
            @Override
            public void onSuccess(Void ignored) {
                if (binding == null) {
                    return;
                }
                setBusy(false);
                binding.statusText.setText(successMessage);
            }

            @Override
            public void onError(AuthRepository.AuthFailure failure) {
                if (binding == null) {
                    return;
                }
                renderError(failure);
            }
        };
    }

    private void renderError(AuthRepository.AuthFailure failure) {
        setBusy(false);
        binding.statusText.setText(failure.message());
    }

    private void renderSession(SessionSnapshot session) {
        binding.statusText.setText(session.canUseAi()
                ? R.string.auth_verified : R.string.auth_unverified);
        binding.emailInput.setText(session.email());
        binding.emailInput.setEnabled(false);
        binding.passwordInput.setVisibility(View.GONE);
        binding.passwordConfirmationInput.setVisibility(View.GONE);
        binding.signInButton.setVisibility(View.GONE);
        binding.registerButton.setVisibility(View.GONE);
        binding.resetButton.setVisibility(View.GONE);
        binding.resendVerificationButton.setVisibility(
                session.canUseAi() ? View.GONE : View.VISIBLE);
        binding.signOutButton.setVisibility(View.VISIBLE);
    }

    private void renderSignedOut() {
        binding.statusText.setText(R.string.auth_signed_out);
        binding.emailInput.setEnabled(true);
        binding.passwordInput.setVisibility(View.VISIBLE);
        binding.passwordConfirmationInput.setVisibility(View.VISIBLE);
        binding.signInButton.setVisibility(View.VISIBLE);
        binding.registerButton.setVisibility(View.VISIBLE);
        binding.resetButton.setVisibility(View.VISIBLE);
        binding.resendVerificationButton.setVisibility(View.GONE);
        binding.signOutButton.setVisibility(View.GONE);
        setAuthActionsEnabled(true);
    }

    private void setBusy(boolean busy) {
        if (busy) {
            binding.statusText.setText(R.string.auth_loading);
        }
        setAuthActionsEnabled(!busy);
    }

    private void setAuthActionsEnabled(boolean enabled) {
        binding.signInButton.setEnabled(enabled);
        binding.registerButton.setEnabled(enabled);
        binding.resetButton.setEnabled(enabled);
        binding.resendVerificationButton.setEnabled(enabled);
        binding.signOutButton.setEnabled(enabled);
    }

    private Credentials credentials() {
        String email = binding.emailInput.getText().toString().trim();
        String password = binding.passwordInput.getText().toString();
        if (email.isEmpty()) {
            binding.emailInput.setError(getString(R.string.auth_email));
            return null;
        }
        if (password.length() < 6) {
            binding.passwordInput.setError(getString(R.string.auth_password));
            return null;
        }
        return new Credentials(email, password);
    }

    @Override
    protected void onDestroy() {
        binding = null;
        super.onDestroy();
    }

    private record Credentials(String email, String password) {}
}
