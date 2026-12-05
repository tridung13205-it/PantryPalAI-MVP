package vn.edu.pantrypal.ui.photo;

import android.net.Uri;
import android.os.Handler;
import android.os.Looper;

import androidx.annotation.NonNull;
import androidx.lifecycle.LiveData;
import androidx.lifecycle.MutableLiveData;
import androidx.lifecycle.ViewModel;
import androidx.lifecycle.ViewModelProvider;

import java.io.IOException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.UUID;
import java.util.concurrent.Executor;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import vn.edu.pantrypal.data.image.ImagePreparationGateway;
import vn.edu.pantrypal.data.image.PreparedImage;
import vn.edu.pantrypal.data.remote.RecognitionGateway;

public final class PhotoFlowViewModel extends ViewModel {
    public static final int MAX_IMAGES = 5;

    public enum Screen { IDLE, PREPARING, PREVIEW, RECOGNIZING, CONFIRM, ERROR }

    public record State(
            Screen screen,
            List<PreparedImage> images,
            List<String> ingredients,
            String message,
            String requestId,
            int currentImage,
            int totalImages) {
        public State {
            images = images == null ? List.of() : List.copyOf(images);
            ingredients = ingredients == null ? List.of() : List.copyOf(ingredients);
        }

        public PreparedImage image() {
            return images.isEmpty() ? null : images.get(0);
        }

        public static State idle() {
            return new State(Screen.IDLE, List.of(), List.of(), null, null, 0, 0);
        }
    }

    private final ImagePreparationGateway imagePreparer;
    private final RecognitionGateway repository;
    private final Executor imageExecutor;
    private final Executor callbackExecutor;
    private final MutableLiveData<State> state = new MutableLiveData<>(State.idle());
    private volatile long generation;
    private List<UUID> idempotencyKeys = List.of();
    private RecognitionGateway.Failure lastFailure;

    public PhotoFlowViewModel(
            ImagePreparationGateway imagePreparer,
            RecognitionGateway repository) {
        this(
                imagePreparer,
                repository,
                Executors.newSingleThreadExecutor(),
                runnable -> new Handler(Looper.getMainLooper()).post(runnable));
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
        select(List.of(source));
    }

    public void select(List<Uri> sources) {
        if (sources == null || sources.isEmpty()) return;
        List<Uri> selection = new ArrayList<>(MAX_IMAGES);
        for (Uri source : sources) {
            if (source != null && selection.size() < MAX_IMAGES) selection.add(source);
        }
        if (selection.isEmpty()) return;

        long operation = ++generation;
        repository.cancel();
        deleteImages(currentImages());
        idempotencyKeys = List.of();
        lastFailure = null;
        state.setValue(new State(
                Screen.PREPARING, List.of(), List.of(), null, null, 0, selection.size()));
        imageExecutor.execute(() -> prepareSelection(operation, selection));
    }

    private void prepareSelection(long operation, List<Uri> sources) {
        List<PreparedImage> preparedImages = new ArrayList<>(sources.size());
        try {
            for (Uri source : sources) {
                PreparedImage prepared = imagePreparer.prepare(source);
                preparedImages.add(prepared);
                if (operation != generation) {
                    deleteImages(preparedImages);
                    return;
                }
            }
            callbackExecutor.execute(() -> completePreparation(operation, preparedImages));
        } catch (IOException | RuntimeException error) {
            deleteImages(preparedImages);
            callbackExecutor.execute(() -> {
                if (operation == generation) {
                    state.setValue(new State(
                            Screen.ERROR, List.of(), List.of(),
                            "Không thể đọc một trong các ảnh đã chọn.", null,
                            0, sources.size()));
                }
            });
        }
    }

    private void completePreparation(long operation, List<PreparedImage> preparedImages) {
        if (operation != generation) {
            deleteImages(preparedImages);
            return;
        }
        List<UUID> keys = new ArrayList<>(preparedImages.size());
        for (int index = 0; index < preparedImages.size(); index++) {
            keys.add(UUID.randomUUID());
        }
        idempotencyKeys = List.copyOf(keys);
        state.setValue(new State(
                Screen.PREVIEW, preparedImages, List.of(), null, null,
                0, preparedImages.size()));
    }

    public void recognize() {
        State current = state.getValue();
        if (current == null || current.images().isEmpty()
                || idempotencyKeys.size() != current.images().size()
                || current.screen() == Screen.RECOGNIZING) {
            return;
        }
        if (current.screen() == Screen.ERROR && lastFailure != null
                && lastFailure.requestId() != null
                && ("AI_UPSTREAM_ERROR".equals(lastFailure.code())
                    || "AI_TIMEOUT".equals(lastFailure.code())
                    || "AI_INVALID_RESPONSE".equals(lastFailure.code()))) {
            List<UUID> freshKeys = new ArrayList<>(idempotencyKeys);
            freshKeys.set(current.currentImage() - 1, UUID.randomUUID());
            idempotencyKeys = List.copyOf(freshKeys);
        }
        lastFailure = null;
        long operation = ++generation;
        recognizeAt(
                operation,
                current.images(),
                0,
                new LinkedHashMap<>(),
                null);
    }

    private void recognizeAt(
            long operation,
            List<PreparedImage> images,
            int index,
            LinkedHashMap<String, String> mergedIngredients,
            String lastRequestId) {
        if (operation != generation) return;
        if (index >= images.size()) {
            state.setValue(new State(
                    Screen.CONFIRM, images, List.copyOf(mergedIngredients.values()),
                    null, lastRequestId, images.size(), images.size()));
            return;
        }

        PreparedImage image = images.get(index);
        state.setValue(new State(
                Screen.RECOGNIZING, images, List.copyOf(mergedIngredients.values()),
                null, lastRequestId, index + 1, images.size()));
        repository.recognize(
                image.file(), image.mimeType(), idempotencyKeys.get(index),
                new RecognitionGateway.Callback() {
                    @Override
                    public void onSuccess(RecognitionGateway.Result result) {
                        if (operation != generation) return;
                        mergeIngredients(mergedIngredients, result.ingredients());
                        recognizeAt(
                                operation,
                                images,
                                index + 1,
                                mergedIngredients,
                                result.requestId().toString());
                    }

                    @Override
                    public void onError(RecognitionGateway.Failure failure) {
                        if (operation == generation) {
                            lastFailure = failure;
                            state.setValue(new State(
                                    Screen.ERROR, images,
                                    List.copyOf(mergedIngredients.values()),
                                    failure.message(), failure.requestId(),
                                    index + 1, images.size()));
                        }
                    }
                });
    }

    private static void mergeIngredients(
            LinkedHashMap<String, String> mergedIngredients,
            List<String> ingredients) {
        for (String ingredient : ingredients) {
            if (ingredient == null) continue;
            String display = ingredient.trim();
            if (display.isEmpty()) continue;
            mergedIngredients.putIfAbsent(display.toLowerCase(Locale.ROOT), display);
        }
    }

    public void retry() { recognize(); }

    public void remove() {
        generation++;
        repository.cancel();
        deleteImages(currentImages());
        idempotencyKeys = List.of();
        lastFailure = null;
        state.setValue(State.idle());
    }

    public void clearAccount() { remove(); }

    private List<PreparedImage> currentImages() {
        State current = state.getValue();
        return current == null ? List.of() : current.images();
    }

    private void deleteImages(List<PreparedImage> images) {
        for (PreparedImage image : images) imagePreparer.delete(image);
    }

    @Override
    protected void onCleared() {
        generation++;
        repository.close();
        deleteImages(currentImages());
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
