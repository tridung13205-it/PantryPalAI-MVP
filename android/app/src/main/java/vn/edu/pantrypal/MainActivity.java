package vn.edu.pantrypal;

import android.net.Uri;
import android.os.Bundle;
import android.view.View;

import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.PickVisualMediaRequest;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.content.FileProvider;
import androidx.lifecycle.ViewModelProvider;

import com.google.firebase.FirebaseApp;
import com.google.firebase.appcheck.FirebaseAppCheck;
import com.google.firebase.auth.FirebaseAuth;

import android.widget.Button;

import java.io.File;
import java.io.IOException;
import java.util.Locale;

import vn.edu.pantrypal.data.auth.AuthRepository;
import vn.edu.pantrypal.data.auth.FirebaseAuthRepository;
import vn.edu.pantrypal.data.auth.SessionManager;
import vn.edu.pantrypal.data.auth.SessionSnapshot;
import vn.edu.pantrypal.data.local.PantryPalDatabaseHelper;
import vn.edu.pantrypal.data.local.SuggestionHistory;
import vn.edu.pantrypal.data.local.SuggestionHistoryRepository;
import vn.edu.pantrypal.data.image.ImagePreparer;
import vn.edu.pantrypal.data.remote.FirebaseAiCredentialsProvider;
import vn.edu.pantrypal.data.remote.ImageRecognitionRepository;
import vn.edu.pantrypal.data.remote.OnlineSuggestionRepository;
import vn.edu.pantrypal.data.remote.RecognitionContractMapper;
import vn.edu.pantrypal.data.remote.SuggestionClientFactory;
import vn.edu.pantrypal.data.remote.SuggestionContractMapper;
import vn.edu.pantrypal.databinding.ActivityMainBinding;
import vn.edu.pantrypal.ui.suggestion.SuggestionFlowViewModel;
import vn.edu.pantrypal.ui.photo.PhotoFlowViewModel;

public final class MainActivity extends AppCompatActivity {
    private ActivityMainBinding binding;
    private AuthRepository authRepository;
    private SuggestionFlowViewModel suggestionViewModel;
    private PhotoFlowViewModel photoViewModel;
    private ImagePreparer imagePreparer;
    private ActivityResultLauncher<PickVisualMediaRequest> photoPicker;
    private ActivityResultLauncher<Uri> cameraCapture;
    private Uri pendingCameraUri;
    private String currentUid;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        binding = ActivityMainBinding.inflate(getLayoutInflater());
        setContentView(binding.getRoot());
        registerPhotoLaunchers();
        if (savedInstanceState != null) {
            String pending = savedInstanceState.getString("pendingCameraUri");
            if (pending != null) pendingCameraUri = Uri.parse(pending);
        }

        if (FirebaseApp.getApps(this).isEmpty()) {
            binding.statusText.setText(R.string.auth_config_required);
            setAuthActionsEnabled(false);
            return;
        }

        authRepository = new FirebaseAuthRepository(
                FirebaseAuth.getInstance(), new SessionManager());
        initializeSuggestionFlow();
        initializePhotoFlow();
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
            if (suggestionViewModel != null) {
                suggestionViewModel.clearAccount();
            }
            if (photoViewModel != null) photoViewModel.clearAccount();
            currentUid = null;
            resetSuggestionUi(binding);
            authRepository.signOut();
            binding.passwordInput.setText("");
            renderSignedOut();
        });
        binding.continueSuggestionButton.setOnClickListener(view -> prepareSuggestion());
        binding.confirmSuggestionButton.setOnClickListener(view -> suggestionViewModel.confirm());
        binding.editSuggestionButton.setOnClickListener(view -> suggestionViewModel.backToHome());
        binding.cancelSuggestionButton.setOnClickListener(view -> suggestionViewModel.backToHome());
        binding.retrySuggestionButton.setOnClickListener(view -> suggestionViewModel.retry());
        binding.errorBackButton.setOnClickListener(view -> suggestionViewModel.backToHome());
        binding.emptyBackButton.setOnClickListener(view -> suggestionViewModel.backToHome());
        binding.resultsBackButton.setOnClickListener(view -> suggestionViewModel.backToHome());
        binding.detailBackButton.setOnClickListener(view -> suggestionViewModel.showResults());
        binding.pickPhotoButton.setOnClickListener(view -> photoPicker.launch(
                new PickVisualMediaRequest.Builder()
                        .setMediaType(ActivityResultContracts.PickVisualMedia.ImageOnly.INSTANCE)
                        .build()));
        binding.cameraPhotoButton.setOnClickListener(view -> launchCamera());
        binding.recognizePhotoButton.setOnClickListener(view -> photoViewModel.recognize());
        binding.removePhotoButton.setOnClickListener(view -> photoViewModel.remove());
        binding.useRecognizedButton.setOnClickListener(view -> useRecognizedIngredients());
    }

    private void initializeSuggestionFlow() {
        try {
            SuggestionContractMapper mapper = new SuggestionContractMapper();
            OnlineSuggestionRepository repository = new OnlineSuggestionRepository(
                    SuggestionClientFactory.create(BuildConfig.API_BASE_URL),
                    new FirebaseAiCredentialsProvider(
                            FirebaseAuth.getInstance(), FirebaseAppCheck.getInstance()),
                    mapper,
                    new SuggestionHistoryRepository(new PantryPalDatabaseHelper(this)));
            suggestionViewModel = new ViewModelProvider(
                    this, new SuggestionFlowViewModel.Factory(repository, mapper))
                    .get(SuggestionFlowViewModel.class);
            suggestionViewModel.state().observe(this, this::renderSuggestionState);
        } catch (RuntimeException error) {
            binding.statusText.setText(R.string.suggestion_api_not_configured);
            binding.onlineFlowContainer.setVisibility(View.GONE);
        }
    }

    private void initializePhotoFlow() {
        try {
            imagePreparer = new ImagePreparer(this);
            ImageRecognitionRepository repository = new ImageRecognitionRepository(
                    SuggestionClientFactory.createRecognition(BuildConfig.API_BASE_URL),
                    new FirebaseAiCredentialsProvider(
                            FirebaseAuth.getInstance(), FirebaseAppCheck.getInstance()),
                    new RecognitionContractMapper());
            photoViewModel = new ViewModelProvider(
                    this, new PhotoFlowViewModel.Factory(imagePreparer, repository))
                    .get(PhotoFlowViewModel.class);
            photoViewModel.state().observe(this, this::renderPhotoState);
        } catch (RuntimeException error) {
            binding.pickPhotoButton.setEnabled(false);
            binding.cameraPhotoButton.setEnabled(false);
        }
    }

    private void registerPhotoLaunchers() {
        photoPicker = registerForActivityResult(
                new ActivityResultContracts.PickVisualMedia(), uri -> {
                    if (uri != null && photoViewModel != null) photoViewModel.select(uri);
                });
        cameraCapture = registerForActivityResult(
                new ActivityResultContracts.TakePicture(), captured -> {
                    Uri uri = pendingCameraUri;
                    pendingCameraUri = null;
                    if (captured && uri != null && photoViewModel != null) {
                        photoViewModel.select(uri);
                    }
                });
    }

    private void launchCamera() {
        if (imagePreparer == null || photoViewModel == null) return;
        try {
            File output = imagePreparer.newCameraFile();
            pendingCameraUri = FileProvider.getUriForFile(
                    this, getPackageName() + ".fileprovider", output);
            cameraCapture.launch(pendingCameraUri);
        } catch (IOException | RuntimeException error) {
            binding.statusText.setText(R.string.photo_camera_error);
        }
    }

    private void useRecognizedIngredients() {
        String ingredients = binding.recognizedIngredientsInput.getText().toString().trim();
        if (ingredients.isEmpty()) {
            binding.recognizedIngredientsInput.setError(getString(R.string.photo_empty_result));
            return;
        }
        binding.ingredientsInput.setText(ingredients);
        photoViewModel.remove();
        prepareSuggestion();
    }

    private void renderPhotoState(PhotoFlowViewModel.State state) {
        if (binding == null || state == null) return;
        boolean idle = state.screen() == PhotoFlowViewModel.Screen.IDLE;
        binding.photoPanel.setVisibility(idle ? View.GONE : View.VISIBLE);
        if (idle) return;
        boolean busy = state.screen() == PhotoFlowViewModel.Screen.PREPARING
                || state.screen() == PhotoFlowViewModel.Screen.RECOGNIZING;
        binding.photoProgress.setVisibility(busy ? View.VISIBLE : View.GONE);
        binding.photoPreview.setVisibility(state.image() == null ? View.GONE : View.VISIBLE);
        if (state.image() != null) {
            binding.photoPreview.setImageURI(Uri.fromFile(state.image().file()));
        }
        binding.recognizePhotoButton.setVisibility(
                state.image() != null && !busy
                        && state.screen() != PhotoFlowViewModel.Screen.CONFIRM
                        ? View.VISIBLE : View.GONE);
        binding.removePhotoButton.setVisibility(busy ? View.GONE : View.VISIBLE);
        binding.recognizedIngredientsInput.setVisibility(
                state.screen() == PhotoFlowViewModel.Screen.CONFIRM ? View.VISIBLE : View.GONE);
        binding.useRecognizedButton.setVisibility(
                state.screen() == PhotoFlowViewModel.Screen.CONFIRM ? View.VISIBLE : View.GONE);
        if (state.screen() == PhotoFlowViewModel.Screen.CONFIRM) {
            binding.recognizedIngredientsInput.setText(String.join(", ", state.ingredients()));
            binding.photoStatusText.setText(state.ingredients().isEmpty()
                    ? R.string.photo_empty_result : R.string.photo_confirm_result);
        } else if (state.screen() == PhotoFlowViewModel.Screen.ERROR) {
            String requestId = state.requestId() == null ? "" : "\nMã yêu cầu: " + state.requestId();
            binding.photoStatusText.setText(state.message() + requestId);
            binding.recognizePhotoButton.setText(R.string.photo_retry);
        } else if (state.screen() == PhotoFlowViewModel.Screen.RECOGNIZING) {
            binding.photoStatusText.setText(R.string.photo_recognizing);
        } else if (state.screen() == PhotoFlowViewModel.Screen.PREPARING) {
            binding.photoStatusText.setText(R.string.photo_preparing);
        } else {
            binding.photoStatusText.setText(R.string.photo_preview_ready);
            binding.recognizePhotoButton.setText(R.string.photo_recognize);
        }
    }

    private void prepareSuggestion() {
        if (suggestionViewModel == null) {
            binding.statusText.setText(R.string.suggestion_api_not_configured);
            return;
        }
        try {
            int servings = Integer.parseInt(binding.servingsInput.getText().toString());
            suggestionViewModel.prepare(
                    binding.ingredientsInput.getText().toString(), servings);
        } catch (RuntimeException error) {
            binding.statusText.setText(R.string.suggestion_invalid_input);
        }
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
        if (currentUid != null && !currentUid.equals(session.uid())) {
            if (suggestionViewModel != null) {
                suggestionViewModel.clearAccount();
            }
            resetSuggestionUi(binding);
            if (photoViewModel != null) photoViewModel.clearAccount();
        }
        currentUid = session.uid();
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
        binding.onlineFlowContainer.setVisibility(
                session.canUseAi() && suggestionViewModel != null ? View.VISIBLE : View.GONE);
    }

    private void renderSignedOut() {
        currentUid = null;
        resetSuggestionUi(binding);
        binding.statusText.setText(R.string.auth_signed_out);
        binding.emailInput.setEnabled(true);
        binding.passwordInput.setVisibility(View.VISIBLE);
        binding.passwordConfirmationInput.setVisibility(View.VISIBLE);
        binding.signInButton.setVisibility(View.VISIBLE);
        binding.registerButton.setVisibility(View.VISIBLE);
        binding.resetButton.setVisibility(View.VISIBLE);
        binding.resendVerificationButton.setVisibility(View.GONE);
        binding.signOutButton.setVisibility(View.GONE);
        binding.onlineFlowContainer.setVisibility(View.GONE);
        setAuthActionsEnabled(true);
    }

    private void renderSuggestionState(SuggestionFlowViewModel.State state) {
        if (binding == null || state == null) {
            return;
        }
        binding.homeContainer.setVisibility(View.GONE);
        binding.confirmContainer.setVisibility(View.GONE);
        binding.loadingContainer.setVisibility(View.GONE);
        binding.errorContainer.setVisibility(View.GONE);
        binding.emptyContainer.setVisibility(View.GONE);
        binding.resultsContainer.setVisibility(View.GONE);
        binding.detailContainer.setVisibility(View.GONE);
        switch (state.screen()) {
            case HOME -> binding.homeContainer.setVisibility(View.VISIBLE);
            case CONFIRM -> {
                binding.confirmContainer.setVisibility(View.VISIBLE);
                binding.confirmText.setText("Nguyên liệu: "
                        + String.join(", ", state.request().ingredients)
                        + "\nKhẩu phần: " + state.request().servings);
            }
            case LOADING -> binding.loadingContainer.setVisibility(View.VISIBLE);
            case ERROR -> renderSuggestionError(state);
            case EMPTY -> binding.emptyContainer.setVisibility(View.VISIBLE);
            case RESULTS -> renderSuggestionResults(state);
            case DETAIL -> renderSuggestionDetail(state);
        }
    }

    private void renderSuggestionError(SuggestionFlowViewModel.State state) {
        binding.errorContainer.setVisibility(View.VISIBLE);
        OnlineSuggestionRepository.Failure failure = state.failure();
        String requestId = failure.requestId() == null ? "" : "\nMã yêu cầu: " + failure.requestId();
        binding.suggestionErrorText.setText(failure.message() + requestId);
        binding.retrySuggestionButton.setVisibility(failure.retryable() ? View.VISIBLE : View.GONE);
        binding.localFallbackButton.setVisibility(
                failure.canUseLocalHistory() ? View.VISIBLE : View.GONE);
    }

    private void renderSuggestionResults(SuggestionFlowViewModel.State state) {
        binding.resultsContainer.setVisibility(View.VISIBLE);
        binding.historySaveStatusText.setText(state.historySaved()
                ? R.string.suggestion_history_saved : R.string.suggestion_history_not_saved);
        binding.resultList.removeAllViews();
        for (int index = 0; index < state.session().recipes().size(); index++) {
            SuggestionHistory.Recipe recipe = state.session().recipes().get(index);
            Button button = new Button(this);
            String time = recipe.cookTimeMinutes() == null
                    ? "" : " · " + recipe.cookTimeMinutes() + " phút";
            button.setText(recipe.title() + time);
            int selected = index;
            button.setOnClickListener(view -> suggestionViewModel.selectRecipe(selected));
            binding.resultList.addView(button);
        }
    }

    private void renderSuggestionDetail(SuggestionFlowViewModel.State state) {
        binding.detailContainer.setVisibility(View.VISIBLE);
        SuggestionHistory.Recipe recipe = state.session().recipes().get(state.selectedRecipe());
        StringBuilder detail = new StringBuilder(recipe.title()).append("\n\nNguyên liệu:\n");
        for (SuggestionHistory.Ingredient ingredient : recipe.ingredients()) {
            detail.append("• ").append(ingredient.displayName());
            if (!ingredient.quantityText().isBlank() || !ingredient.unit().isBlank()) {
                detail.append(": ").append(ingredient.quantityText())
                        .append(' ').append(ingredient.unit());
            }
            detail.append(" [").append(ingredient.availability()).append("]\n");
        }
        detail.append("\nCách làm:\n");
        for (int index = 0; index < recipe.steps().size(); index++) {
            detail.append(String.format(Locale.ROOT, "%d. %s%n", index + 1, recipe.steps().get(index)));
        }
        binding.detailText.setText(detail.toString());
    }

    static void resetSuggestionUi(ActivityMainBinding binding) {
        binding.ingredientsInput.setText("");
        binding.servingsInput.setText("2");
        binding.confirmText.setText("");
        binding.suggestionErrorText.setText("");
        binding.historySaveStatusText.setText("");
        binding.detailText.setText("");
        binding.resultList.removeAllViews();
        binding.confirmContainer.setVisibility(View.GONE);
        binding.loadingContainer.setVisibility(View.GONE);
        binding.errorContainer.setVisibility(View.GONE);
        binding.emptyContainer.setVisibility(View.GONE);
        binding.resultsContainer.setVisibility(View.GONE);
        binding.detailContainer.setVisibility(View.GONE);
        binding.homeContainer.setVisibility(View.VISIBLE);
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

    @Override
    protected void onSaveInstanceState(Bundle outState) {
        if (pendingCameraUri != null) {
            outState.putString("pendingCameraUri", pendingCameraUri.toString());
        }
        super.onSaveInstanceState(outState);
    }

    private record Credentials(String email, String password) {}
}
