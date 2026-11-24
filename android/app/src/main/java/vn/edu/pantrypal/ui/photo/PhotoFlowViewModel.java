package vn.edu.pantrypal.ui.photo;

import android.net.Uri;

import androidx.annotation.NonNull;
import androidx.lifecycle.LiveData;
import androidx.lifecycle.MutableLiveData;
import androidx.lifecycle.ViewModel;
import androidx.lifecycle.ViewModelProvider;

import java.io.IOException;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Executor;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import vn.edu.pantrypal.data.image.ImagePreparationGateway;
import vn.edu.pantrypal.data.image.PreparedImage;
import vn.edu.pantrypal.data.remote.RecognitionGateway;

public final class PhotoFlowViewModel extends ViewModel {
    public enum Screen { IDLE, PREPARING, PREVIEW, RECOGNIZING, CONFIRM, ERROR }

    public record State(
            Screen screen,
            PreparedImage image,
            List<String> ingredients,
            String message,
            String requestId) {
        public State {
            ingredients = ingredients == null ? List.of() : List.copyOf(ingredients);
        }
        public static State idle() { return new State(Screen.IDLE, null, List.of(), null, null); }
    }

    private final ImagePreparationGateway imagePreparer;
    private final RecognitionGateway repository;
    private final Executor imageExecutor;
    private final Executor callbackExecutor;
    private final MutableLiveData<State> state = new MutableLiveData<>(State.idle());
    private long generation;
    private UUID idempotencyKey;

    public PhotoFlowViewModel(
            ImagePreparationGateway imagePreparer,
            RecognitionGateway repository) {
        this(imagePreparer, repository, Executors.newSingleThreadExecutor(), Runnable::run);
    }

    PhotoFlowViewModel(
            ImagePreparationGateway imagePreparer,
            RecognitionGateway repository,
            Executor imageExecutor,
            Executor callbackExecutor) {
        this.imagePreparer = imagePreparer;
        this.repository = repository;
        this.imageExecutor = imageExecutor;
        this.callbackExecutor = callbackExecutor;
    }

    public LiveData<State> state() { return state; }

    public void select(Uri source) {
        long operation = ++generation;
        repository.cancel();
        PreparedImage previous = currentImage();
        if (previous != null) imagePreparer.delete(previous);
        idempotencyKey = null;
        state.setValue(new State(Screen.PREPARING, null, List.of(), null, null));
        imageExecutor.execute(() -> {
            try {
                PreparedImage prepared = imagePreparer.prepare(source);
                callbackExecutor.execute(() -> {
                    if (operation != generation) {
                        imagePreparer.delete(prepared);
                        return;
                    }
                    idempotencyKey = UUID.randomUUID();
                    state.setValue(new State(
                            Screen.PREVIEW, prepared, List.of(), null, null));
                });
            } catch (IOException | RuntimeException error) {
                callbackExecutor.execute(() -> {
                    if (operation == generation) {
                        state.setValue(new State(
                                Screen.ERROR, null, List.of(),
                                "Không thể đọc ảnh đã chọn.", null));
                    }
                });
            }
        });
    }

    public void recognize() {
        State current = state.getValue();
        if (current == null || current.image() == null || idempotencyKey == null
                || current.screen() == Screen.RECOGNIZING) {
            return;
        }
        long operation = ++generation;
        PreparedImage image = current.image();
        state.setValue(new State(Screen.RECOGNIZING, image, List.of(), null, null));
        repository.recognize(
                image.file(), image.mimeType(), idempotencyKey,
                new RecognitionGateway.Callback() {
                    @Override
                    public void onSuccess(RecognitionGateway.Result result) {
                        if (operation == generation) {
                            state.setValue(new State(
                                    Screen.CONFIRM, image, result.ingredients(), null,
                                    result.requestId().toString()));
                        }
                    }

                    @Override
                    public void onError(RecognitionGateway.Failure failure) {
                        if (operation == generation) {
                            state.setValue(new State(
                                    Screen.ERROR, image, List.of(), failure.message(),
                                    failure.requestId()));
                        }
                    }
                });
    }

    public void retry() { recognize(); }

    public void remove() {
        generation++;
        repository.cancel();
        PreparedImage image = currentImage();
        if (image != null) imagePreparer.delete(image);
        idempotencyKey = null;
        state.setValue(State.idle());
    }

    public void clearAccount() { remove(); }

    private PreparedImage currentImage() {
        State current = state.getValue();
        return current == null ? null : current.image();
    }

    @Override
    protected void onCleared() {
        generation++;
        repository.close();
        PreparedImage image = currentImage();
        if (image != null) imagePreparer.delete(image);
        if (imageExecutor instanceof ExecutorService service) service.shutdownNow();
    }

    public static final class Factory implements ViewModelProvider.Factory {
        private final ImagePreparationGateway preparer;
        private final RecognitionGateway repository;

        public Factory(ImagePreparationGateway preparer, RecognitionGateway repository) {
            this.preparer = preparer;
            this.repository = repository;
        }

        @NonNull
        @Override
        @SuppressWarnings("unchecked")
        public <T extends ViewModel> T create(@NonNull Class<T> modelClass) {
            if (!modelClass.isAssignableFrom(PhotoFlowViewModel.class)) {
                throw new IllegalArgumentException("Unknown ViewModel class");
            }
            return (T) new PhotoFlowViewModel(preparer, repository);
        }
    }
}
