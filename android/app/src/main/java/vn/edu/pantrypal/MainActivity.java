package vn.edu.pantrypal;

import android.net.Uri;
import android.os.Bundle;
import android.text.SpannableString;
import android.text.Spanned;
import android.text.style.ForegroundColorSpan;
import android.text.style.StyleSpan;
import android.view.View;
import android.graphics.Typeface;

import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.PickVisualMediaRequest;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.activity.OnBackPressedCallback;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.content.FileProvider;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsCompat;
import androidx.lifecycle.ViewModelProvider;

import com.google.firebase.FirebaseApp;
import com.google.firebase.appcheck.FirebaseAppCheck;
import com.google.firebase.auth.FirebaseAuth;

import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;
import com.google.android.material.button.MaterialButton;

import java.io.File;
import java.io.IOException;
import java.util.HashSet;
import java.util.Set;

import vn.edu.pantrypal.data.auth.AuthRepository;
import vn.edu.pantrypal.data.auth.FirebaseAuthRepository;
import vn.edu.pantrypal.data.auth.SessionManager;
import vn.edu.pantrypal.data.auth.SessionSnapshot;
import vn.edu.pantrypal.data.local.PantryPalDatabaseHelper;
import vn.edu.pantrypal.data.local.LocalLibraryRepository;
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
import vn.edu.pantrypal.ui.library.LocalLibraryViewModel;
import vn.edu.pantrypal.ui.photo.PhotoFlowViewModel;

public final class MainActivity extends AppCompatActivity {
    private enum AppScreen { LOGIN, REGISTER, HOME }

    private ActivityMainBinding binding;
    private AuthRepository authRepository;
    private SuggestionFlowViewModel suggestionViewModel;
    private PhotoFlowViewModel photoViewModel;
    private LocalLibraryViewModel localLibraryViewModel;
    private ImagePreparer imagePreparer;
    private ActivityResultLauncher<PickVisualMediaRequest> photoPicker;
    private ActivityResultLauncher<Uri> cameraCapture;
    private Uri pendingCameraUri;
    private String currentUid;
    private AppScreen currentScreen = AppScreen.LOGIN;
    private String pendingOnlineFavoriteId;
    private final Set<String> savedOnlineFavoriteIds = new HashSet<>();

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        binding = ActivityMainBinding.inflate(getLayoutInflater());
        setContentView(binding.getRoot());
        ViewCompat.setOnApplyWindowInsetsListener(binding.getRoot(), (view, insets) -> {
            Insets systemBars = insets.getInsets(WindowInsetsCompat.Type.systemBars());
            view.setPadding(systemBars.left, systemBars.top, systemBars.right, systemBars.bottom);
            return insets;
        });
        registerPhotoLaunchers();
        AppScreen restoredScreen = AppScreen.LOGIN;
        if (savedInstanceState != null) {
            String pending = savedInstanceState.getString("pendingCameraUri");
            if (pending != null) pendingCameraUri = Uri.parse(pending);
            String screen = savedInstanceState.getString("appScreen");
            if (screen != null) {
                try {
                    restoredScreen = AppScreen.valueOf(screen);
                } catch (IllegalArgumentException ignored) {
                    // Fall back to the session-derived screen.
                }
            }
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
        initializeLocalLibrary();
        bindActions();
        authRepository.restoreSession().ifPresentOrElse(
                this::renderSession, this::renderSignedOut);
        if (restoredScreen == AppScreen.REGISTER && currentScreen == AppScreen.LOGIN
                && currentUid == null) {
            showScreen(AppScreen.REGISTER);
        }
    }

    private void bindActions() {
        binding.signInButton.setOnClickListener(view -> signIn());
        binding.registerButton.setOnClickListener(view -> register());
        binding.showRegisterButton.setOnClickListener(view -> showScreen(AppScreen.REGISTER));
        binding.backToLoginButton.setOnClickListener(view -> showScreen(AppScreen.LOGIN));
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
        getOnBackPressedDispatcher().addCallback(this, new OnBackPressedCallback(true) {
            @Override
            public void handleOnBackPressed() {
                if (currentScreen == AppScreen.REGISTER) {
                    if (binding.backToLoginButton.isEnabled()) showScreen(AppScreen.LOGIN);
                } else {
                    setEnabled(false);
                    getOnBackPressedDispatcher().onBackPressed();
                }
            }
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
        binding.detailFavoriteButton.setOnClickListener(view -> {
            SuggestionFlowViewModel.State current = suggestionViewModel.state().getValue();
            if (current == null || current.screen() != SuggestionFlowViewModel.Screen.DETAIL
                    || !current.historySaved()) return;
            String recipeId = current.session().recipes().get(current.selectedRecipe()).recipeId();
            pendingOnlineFavoriteId = recipeId;
            binding.detailFavoriteButton.setEnabled(false);
            localLibraryViewModel.setFavorite(recipeId, true);
        });
        binding.pickPhotoButton.setOnClickListener(view -> launchPhotoPicker());
        binding.cameraPhotoButton.setOnClickListener(view -> launchCamera());
        binding.recognizePhotoButton.setOnClickListener(view -> photoViewModel.recognize());
        binding.removePhotoButton.setOnClickListener(view -> {
            photoViewModel.remove();
            suggestionViewModel.backToHome();
        });
        binding.useRecognizedButton.setOnClickListener(view -> useRecognizedIngredients());
        binding.historyButton.setOnClickListener(view -> localLibraryViewModel.loadHistory());
        binding.favoritesButton.setOnClickListener(view ->
                localLibraryViewModel.loadFavorites(binding.localInput.getText().toString()));
        binding.offlineRecommendButton.setOnClickListener(view ->
                localLibraryViewModel.recommend(binding.localInput.getText().toString()));
        binding.localFallbackButton.setOnClickListener(view -> {
            SuggestionFlowViewModel.State online = suggestionViewModel.state().getValue();
            if (online != null && online.request() != null) {
                String inputs = String.join(", ", online.request().ingredients);
                binding.localInput.setText(inputs);
                suggestionViewModel.backToHome();
                localLibraryViewModel.recommend(inputs);
            }
        });
        binding.localFavoriteButton.setOnClickListener(view -> {
            LocalLibraryViewModel.State local = localLibraryViewModel.state().getValue();
            if (local != null && local.detail() != null) {
                localLibraryViewModel.setFavorite(local.detail().recipeId(), true);
            }
        });
    }

    private void initializeLocalLibrary() {
        LocalLibraryRepository repository = new LocalLibraryRepository(
                new PantryPalDatabaseHelper(this));
        localLibraryViewModel = new ViewModelProvider(
                this, new LocalLibraryViewModel.Factory(repository))
                .get(LocalLibraryViewModel.class);
        localLibraryViewModel.state().observe(this, this::renderLocalLibrary);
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
            binding.continueSuggestionButton.setEnabled(false);
            binding.homeStatusText.setText(R.string.suggestion_api_not_configured);
            binding.homeStatusText.setVisibility(View.VISIBLE);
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
                new ActivityResultContracts.PickMultipleVisualMedia(PhotoFlowViewModel.MAX_IMAGES),
                uris -> {
                    if (!uris.isEmpty() && photoViewModel != null) {
                        suggestionViewModel.backToHome();
                        photoViewModel.select(uris);
                    }
                });
        cameraCapture = registerForActivityResult(
                new ActivityResultContracts.TakePicture(), captured -> {
                    Uri uri = pendingCameraUri;
                    pendingCameraUri = null;
                    if (captured && uri != null && photoViewModel != null) {
                        suggestionViewModel.backToHome();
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
            pendingCameraUri = null;
            Toast.makeText(this, R.string.photo_camera_error, Toast.LENGTH_SHORT).show();
        }
    }

    private void launchPhotoPicker() {
        try {
            photoPicker.launch(new PickVisualMediaRequest.Builder()
                    .setMediaType(ActivityResultContracts.PickVisualMedia.ImageOnly.INSTANCE)
                    .build());
        } catch (android.content.ActivityNotFoundException | SecurityException error) {
            Toast.makeText(this, R.string.photo_picker_error, Toast.LENGTH_SHORT).show();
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
        binding.emptyContainer.setVisibility(View.GONE);
        binding.errorContainer.setVisibility(View.GONE);
        boolean busy = state.screen() == PhotoFlowViewModel.Screen.PREPARING
                || state.screen() == PhotoFlowViewModel.Screen.RECOGNIZING;
        binding.photoProgress.setVisibility(busy ? View.VISIBLE : View.GONE);
        binding.photoPreview.setVisibility(state.image() == null ? View.GONE : View.VISIBLE);
        if (state.image() != null) {
            binding.photoPreview.setImageURI(Uri.fromFile(state.image().file()));
        } else {
            binding.photoPreview.setImageDrawable(null);
        }
        binding.recognizePhotoButton.setVisibility(
                state.image() != null && !busy
                        && state.screen() != PhotoFlowViewModel.Screen.CONFIRM
                        ? View.VISIBLE : View.GONE);
        binding.removePhotoButton.setVisibility(View.VISIBLE);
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
            String message = localizeAiError(state.message());
            binding.photoStatusText.setText(message + requestId);
            binding.recognizePhotoButton.setText(R.string.photo_retry);
        } else if (state.screen() == PhotoFlowViewModel.Screen.RECOGNIZING) {
            binding.photoStatusText.setText(getString(
                    R.string.photo_recognizing_progress,
                    state.currentImage(), state.totalImages()));
        } else if (state.screen() == PhotoFlowViewModel.Screen.PREPARING) {
            binding.photoStatusText.setText(getString(
                    R.string.photo_preparing_count, state.totalImages()));
        } else {
            binding.photoStatusText.setText(getString(
                    R.string.photo_preview_ready_count, state.totalImages()));
            binding.recognizePhotoButton.setText(R.string.photo_recognize);
        }
    }

    private void prepareSuggestion() {
        if (suggestionViewModel == null) {
            return;
        }
        int servings;
        try {
            servings = Integer.parseInt(binding.servingsInput.getText().toString().trim());
        } catch (NumberFormatException error) {
            binding.servingsInput.setError(getString(R.string.suggestion_invalid_input));
            return;
        }
        suggestionViewModel.prepare(binding.ingredientsInput.getText().toString(), servings);
    }

    private void signIn() {
        Credentials credentials = credentials(
                binding.emailInput.getText().toString(),
                binding.passwordInput.getText().toString(),
                binding.emailInput,
                binding.passwordInput);
        if (credentials == null) {
            return;
        }
        setBusy(true);
        authRepository.signIn(
                credentials.email(), credentials.password(), sessionCallback(false));
    }

    private void register() {
        Credentials credentials = credentials(
                binding.registerEmailInput.getText().toString(),
                binding.registerPasswordInput.getText().toString(),
                binding.registerEmailInput,
                binding.registerPasswordInput);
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
        authRepository.register(
                credentials.email(), credentials.password(), sessionCallback(true));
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

    private AuthRepository.Callback<SessionSnapshot> sessionCallback(boolean registration) {
        return new AuthRepository.Callback<>() {
            @Override
            public void onSuccess(SessionSnapshot session) {
                if (binding == null) {
                    return;
                }
                setBusy(false);
                if (registration) {
                    binding.registerPasswordInput.setText("");
                    binding.passwordConfirmationInput.setText("");
                    binding.emailInput.setText(session.email());
                    authRepository.signOut();
                    currentUid = null;
                    showScreen(AppScreen.LOGIN);
                    binding.statusText.setText(R.string.auth_verification_sent);
                } else {
                    binding.passwordInput.setText("");
                    renderSession(session);
                }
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
        TextView status = visibleAuthStatus();
        status.setText(failure.message());
        status.setVisibility(View.VISIBLE);
    }

    private void renderSession(SessionSnapshot session) {
        if (currentUid != null && !currentUid.equals(session.uid())) {
            pendingOnlineFavoriteId = null;
            savedOnlineFavoriteIds.clear();
            if (suggestionViewModel != null) {
                suggestionViewModel.clearAccount();
            }
            resetSuggestionUi(binding);
            if (photoViewModel != null) photoViewModel.clearAccount();
        }
        currentUid = session.uid();
        localLibraryViewModel.bindOwner(session.uid());
        binding.statusText.setText(session.canUseAi()
                ? R.string.auth_verified : R.string.auth_unverified);
        binding.emailInput.setText(session.email());
        binding.resendVerificationButton.setVisibility(
                session.canUseAi() ? View.GONE : View.VISIBLE);
        binding.signOutButton.setVisibility(session.canUseAi() ? View.VISIBLE : View.GONE);
        if (session.canUseAi()) {
            showScreen(AppScreen.HOME);
        } else {
            showScreen(AppScreen.LOGIN);
        }
    }

    private void renderSignedOut() {
        currentUid = null;
        savedOnlineFavoriteIds.clear();
        pendingOnlineFavoriteId = null;
        if (localLibraryViewModel != null) localLibraryViewModel.bindOwner(null);
        resetSuggestionUi(binding);
        resetLocalUi();
        binding.statusText.setText(R.string.auth_signed_out);
        binding.resendVerificationButton.setVisibility(View.GONE);
        binding.signOutButton.setVisibility(View.GONE);
        showScreen(AppScreen.LOGIN);
        setAuthActionsEnabled(true);
    }

    private void showScreen(AppScreen screen) {
        currentScreen = screen;
        binding.statusText.setVisibility(screen == AppScreen.HOME ? View.GONE : View.VISIBLE);
        binding.loginContainer.setVisibility(screen == AppScreen.LOGIN ? View.VISIBLE : View.GONE);
        binding.registerContainer.setVisibility(
                screen == AppScreen.REGISTER ? View.VISIBLE : View.GONE);
        binding.onlineFlowContainer.setVisibility(
                screen == AppScreen.HOME ? View.VISIBLE : View.GONE);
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
        binding.localLibraryContainer.setVisibility(
                state.screen() == SuggestionFlowViewModel.Screen.HOME ? View.VISIBLE : View.GONE);
        binding.homeHeader.setVisibility(
                state.screen() == SuggestionFlowViewModel.Screen.HOME ? View.VISIBLE : View.GONE);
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
        String message = "AI_UPSTREAM_ERROR".equals(failure.code())
                ? getString(R.string.ai_provider_unavailable)
                : localizeAiError(failure.message());
        binding.suggestionErrorText.setText(message + requestId);
        binding.retrySuggestionButton.setVisibility(failure.retryable() ? View.VISIBLE : View.GONE);
        binding.localFallbackButton.setVisibility(
                failure.canUseLocalHistory() ? View.VISIBLE : View.GONE);
        binding.localFallbackButton.setEnabled(failure.canUseLocalHistory());
    }

    private String localizeAiError(String message) {
        if ("AI provider is temporarily unavailable".equals(message)) {
            return getString(R.string.ai_provider_unavailable);
        }
        if ("AI quota exceeded".equals(message)) {
            return getString(R.string.ai_quota_exceeded);
        }
        if ("Request limit exceeded".equals(message)) {
            return getString(R.string.ai_rate_limited);
        }
        return message;
    }

    private void renderSuggestionResults(SuggestionFlowViewModel.State state) {
        binding.resultsContainer.setVisibility(View.VISIBLE);
        binding.historySaveStatusText.setText(state.historySaved()
                ? R.string.suggestion_history_saved : R.string.suggestion_history_not_saved);
        binding.resultList.removeAllViews();
        for (int index = 0; index < state.session().recipes().size(); index++) {
            SuggestionHistory.Recipe recipe = state.session().recipes().get(index);
            MaterialButton button = recipeButton(binding.resultList);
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
        binding.detailText.setText(recipe.title());
        binding.detailMetaText.setText(recipe.cookTimeMinutes() == null
                ? getString(R.string.detail_meta_servings, recipe.servings())
                : getString(R.string.detail_meta_time,
                        recipe.cookTimeMinutes(), recipe.servings()));
        binding.detailIngredientsList.removeAllViews();
        for (SuggestionHistory.Ingredient ingredient : recipe.ingredients()) {
            StringBuilder label = new StringBuilder(ingredient.displayName());
            if (!ingredient.quantityText().isBlank() || !ingredient.unit().isBlank()) {
                label.append(" · ").append(ingredient.quantityText());
                if (!ingredient.unit().isBlank()) label.append(' ').append(ingredient.unit());
            }
            String status = availabilityLabel(ingredient.availability());
            TextView row = recipeRow(label + "\n" + status);
            SpannableString styled = new SpannableString(row.getText());
            int statusStart = styled.length() - status.length();
            styled.setSpan(new ForegroundColorSpan(getColor(
                    "MISSING".equals(ingredient.availability())
                            ? R.color.secondary : R.color.primary)),
                    statusStart, styled.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            styled.setSpan(new StyleSpan(Typeface.BOLD), statusStart, styled.length(),
                    Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            row.setText(styled);
            binding.detailIngredientsList.addView(row);
        }
        binding.detailStepsList.removeAllViews();
        for (int index = 0; index < recipe.steps().size(); index++) {
            TextView row = recipeRow((index + 1) + ".  " + recipe.steps().get(index));
            binding.detailStepsList.addView(row);
        }
        boolean alreadyFavorite = savedOnlineFavoriteIds.contains(recipe.recipeId());
        binding.detailFavoriteButton.setEnabled(state.historySaved()
                && !alreadyFavorite && pendingOnlineFavoriteId == null);
        binding.detailFavoriteButton.setText(!state.historySaved()
                ? R.string.detail_favorite_unavailable
                : alreadyFavorite ? R.string.detail_favorite_saved : R.string.detail_add_favorite);
    }

    private TextView recipeRow(String text) {
        TextView row = new TextView(this);
        row.setText(text);
        row.setTextColor(getColor(R.color.text_primary));
        row.setTextSize(15);
        row.setLineSpacing(0, 1.1f);
        int padding = Math.round(14 * getResources().getDisplayMetrics().density);
        row.setPadding(padding, padding, padding, padding);
        row.setBackgroundResource(R.drawable.bg_recipe_row);
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        params.bottomMargin = Math.round(8 * getResources().getDisplayMetrics().density);
        row.setLayoutParams(params);
        return row;
    }

    private String availabilityLabel(String availability) {
        return switch (availability) {
            case "AVAILABLE" -> getString(R.string.detail_available);
            case "MISSING" -> getString(R.string.detail_missing);
            default -> getString(R.string.detail_unknown);
        };
    }

    static void resetSuggestionUi(ActivityMainBinding binding) {
        binding.ingredientsInput.setText("");
        binding.servingsInput.setText("2");
        binding.confirmText.setText("");
        binding.suggestionErrorText.setText("");
        binding.historySaveStatusText.setText("");
        binding.detailText.setText("");
        binding.detailMetaText.setText("");
        binding.detailIngredientsList.removeAllViews();
        binding.detailStepsList.removeAllViews();
        binding.resultList.removeAllViews();
        binding.confirmContainer.setVisibility(View.GONE);
        binding.loadingContainer.setVisibility(View.GONE);
        binding.errorContainer.setVisibility(View.GONE);
        binding.emptyContainer.setVisibility(View.GONE);
        binding.resultsContainer.setVisibility(View.GONE);
        binding.detailContainer.setVisibility(View.GONE);
        binding.homeContainer.setVisibility(View.VISIBLE);
    }

    private void renderLocalLibrary(LocalLibraryViewModel.State state) {
        if (binding == null || state == null) return;
        if (pendingOnlineFavoriteId != null
                && (state.screen() == LocalLibraryViewModel.Screen.FAVORITES
                || state.screen() == LocalLibraryViewModel.Screen.ERROR)) {
            boolean saved = state.favorites().stream().anyMatch(
                    favorite -> favorite.recipeId().equals(pendingOnlineFavoriteId));
            if (saved) savedOnlineFavoriteIds.add(pendingOnlineFavoriteId);
            binding.detailFavoriteButton.setEnabled(!saved);
            binding.detailFavoriteButton.setText(saved
                    ? R.string.detail_favorite_saved : R.string.detail_add_favorite);
            if (!saved) Toast.makeText(this, R.string.detail_favorite_error, Toast.LENGTH_SHORT).show();
            pendingOnlineFavoriteId = null;
        }
        binding.localLoading.setVisibility(
                state.screen() == LocalLibraryViewModel.Screen.LOADING ? View.VISIBLE : View.GONE);
        binding.localResultList.removeAllViews();
        binding.localDetailText.setText("");
        binding.localFavoriteButton.setVisibility(View.GONE);
        binding.localStatusText.setText(state.message());
        switch (state.screen()) {
            case HIDDEN -> resetLocalUi();
            case LOADING -> binding.localStatusText.setText(R.string.local_loading);
            case EMPTY, ERROR -> binding.localStatusText.setText(state.message());
            case HISTORY -> renderHistory(state);
            case FAVORITES -> renderFavorites(state);
            case OFFLINE -> renderOffline(state);
            case DETAIL -> renderLocalDetail(state);
        }
    }

    private void renderHistory(LocalLibraryViewModel.State state) {
        binding.localStatusText.setText(R.string.local_recent_history);
        for (LocalLibraryRepository.HistoryItem item : state.history()) {
            LinearLayout group = addHistoryGroup();
            TextView header = new TextView(this);
            header.setText(getString(R.string.local_history_inputs,
                    String.join(", ", item.inputs())));
            header.setTextColor(getColor(R.color.text_primary));
            header.setTextSize(15);
            header.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
            group.addView(header);
            for (LocalLibraryRepository.RecipeSummary recipe : item.recipes()) {
                MaterialButton open = recipeButton(group);
                open.setText(recipe.title());
                open.setOnClickListener(view ->
                        localLibraryViewModel.showRecipe(recipe.recipeId()));
                group.addView(open);
            }
            MaterialButton delete = dangerButton(group);
            delete.setText(R.string.local_delete);
            delete.setOnClickListener(view -> new androidx.appcompat.app.AlertDialog.Builder(this)
                    .setMessage(R.string.local_delete_confirmation)
                    .setNegativeButton(R.string.local_cancel, null)
                    .setPositiveButton(R.string.local_delete, (dialog, which) ->
                            localLibraryViewModel.deleteSession(item.sessionId()))
                    .show());
            group.addView(delete);
        }
    }

    private void renderFavorites(LocalLibraryViewModel.State state) {
        binding.localStatusText.setText(R.string.local_favorite_recipes);
        for (LocalLibraryRepository.RecipeSummary recipe : state.favorites()) {
            LinearLayout group = addHistoryGroup();
            MaterialButton open = recipeButton(group);
            open.setText(recipe.title());
            open.setOnClickListener(view -> localLibraryViewModel.showRecipe(recipe.recipeId()));
            MaterialButton remove = dangerButton(group);
            remove.setText(R.string.local_remove_favorite);
            remove.setOnClickListener(view ->
                    localLibraryViewModel.setFavorite(recipe.recipeId(), false));
            group.addView(open);
            group.addView(remove);
        }
    }

    private void renderOffline(LocalLibraryViewModel.State state) {
        binding.localStatusText.setText(R.string.local_offline_source);
        for (LocalLibraryRepository.OfflineResult result : state.offline()) {
            LinearLayout group = addHistoryGroup();
            MaterialButton open = recipeButton(group);
            String availability = result.match().missingNames().isEmpty()
                    ? getString(R.string.local_enough_ingredients)
                    : getString(R.string.local_missing_ingredients,
                            String.join(", ", result.match().missingNames()));
            open.setText(result.recipe().title());
            open.setOnClickListener(view -> localLibraryViewModel.showOfflineResult(result));
            group.addView(open);
            TextView status = new TextView(this);
            status.setText(availability);
            status.setTextColor(getColor(R.color.text_secondary));
            status.setTextSize(14);
            status.setPadding(dp(8), dp(8), dp(8), 0);
            group.addView(status);
        }
    }

    private LinearLayout addHistoryGroup() {
        LinearLayout group = new LinearLayout(this);
        group.setOrientation(LinearLayout.VERTICAL);
        group.setBackgroundResource(R.drawable.bg_history_group);
        group.setPadding(dp(14), dp(14), dp(14), dp(14));
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        params.bottomMargin = dp(14);
        binding.localResultList.addView(group, params);
        return group;
    }

    private MaterialButton recipeButton(LinearLayout parent) {
        return (MaterialButton) getLayoutInflater().inflate(R.layout.item_recipe_button, parent, false);
    }

    private MaterialButton dangerButton(LinearLayout parent) {
        return (MaterialButton) getLayoutInflater().inflate(R.layout.item_danger_button, parent, false);
    }

    private int dp(int value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }

    private void renderLocalDetail(LocalLibraryViewModel.State state) {
        SuggestionHistory.Recipe recipe = state.detail();
        if (recipe == null) return;
        binding.localStatusText.setText("");
        StringBuilder text = new StringBuilder(recipe.title()).append("\n\n");
        if (state.offlineDetail() != null) {
            text.append(getString(R.string.local_detail_source)).append('\n')
                    .append(getString(R.string.local_detail_matched,
                            String.join(", ", state.offlineDetail().match().matchedNames())))
                    .append('\n')
                    .append(getString(R.string.local_detail_missing,
                            state.offlineDetail().match().missingNames().isEmpty()
                                    ? getString(R.string.local_none)
                                    : String.join(", ",
                                            state.offlineDetail().match().missingNames())))
                    .append("\n\n");
        }
        for (SuggestionHistory.Ingredient ingredient : recipe.ingredients()) {
            text.append("• ").append(ingredient.displayName()).append('\n');
        }
        text.append('\n').append(getString(R.string.local_steps)).append('\n');
        for (int index = 0; index < recipe.steps().size(); index++) {
            text.append(index + 1).append(". ").append(recipe.steps().get(index)).append('\n');
        }
        binding.localDetailText.setText(text.toString());
        binding.localFavoriteButton.setVisibility(View.VISIBLE);
    }

    private void resetLocalUi() {
        if (binding == null) return;
        binding.localInput.setText("");
        binding.localStatusText.setText("");
        binding.localDetailText.setText("");
        binding.localFavoriteButton.setVisibility(View.GONE);
        binding.localResultList.removeAllViews();
        binding.localLoading.setVisibility(View.GONE);
    }

    private void setBusy(boolean busy) {
        if (busy) {
            TextView status = visibleAuthStatus();
            status.setText(R.string.auth_loading);
            status.setVisibility(View.VISIBLE);
        }
        setAuthActionsEnabled(!busy);
    }

    private TextView visibleAuthStatus() {
        return currentScreen == AppScreen.REGISTER ? binding.registerStatusText : binding.statusText;
    }

    private void setAuthActionsEnabled(boolean enabled) {
        binding.signInButton.setEnabled(enabled);
        binding.registerButton.setEnabled(enabled);
        binding.showRegisterButton.setEnabled(enabled);
        binding.backToLoginButton.setEnabled(enabled);
        binding.resetButton.setEnabled(enabled);
        binding.resendVerificationButton.setEnabled(enabled);
        binding.signOutButton.setEnabled(enabled);
    }

    private Credentials credentials(
            String rawEmail,
            String password,
            android.widget.EditText emailInput,
            android.widget.EditText passwordInput) {
        String email = rawEmail.trim();
        if (email.isEmpty()) {
            emailInput.setError(getString(R.string.auth_email));
            return null;
        }
        if (password.length() < 6) {
            passwordInput.setError(getString(R.string.auth_password));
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
        outState.putString("appScreen", currentScreen.name());
        super.onSaveInstanceState(outState);
    }

    private record Credentials(String email, String password) {}
}
