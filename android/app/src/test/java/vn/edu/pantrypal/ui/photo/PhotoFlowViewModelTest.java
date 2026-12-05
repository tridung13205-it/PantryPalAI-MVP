package vn.edu.pantrypal.ui.photo;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotEquals;

import android.net.Uri;

import androidx.arch.core.executor.testing.InstantTaskExecutorRule;

import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.annotation.Config;
import org.robolectric.RobolectricTestRunner;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import vn.edu.pantrypal.data.image.ImagePreparationGateway;
import vn.edu.pantrypal.data.image.PreparedImage;
import vn.edu.pantrypal.data.remote.RecognitionGateway;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 35)
public final class PhotoFlowViewModelTest {
    @Rule public final InstantTaskExecutorRule instantTaskExecutorRule =
            new InstantTaskExecutorRule();

    @Test
    public void recognizesImagesSequentiallyAndMergesIngredients() {
        FakePreparer preparer = new FakePreparer();
        FakeGateway gateway = new FakeGateway();
        PhotoFlowViewModel viewModel = viewModel(preparer, gateway);
        viewModel.select(List.of(uri(1), uri(2)));

        assertEquals(2, viewModel.state().getValue().images().size());
        viewModel.recognize();
        assertEquals(1, gateway.requests.size());
        assertEquals(1, viewModel.state().getValue().currentImage());

        gateway.succeed(0, List.of("Trứng", "Cà chua"));
        assertEquals(2, gateway.requests.size());
        assertEquals(2, viewModel.state().getValue().currentImage());
        gateway.succeed(1, List.of(" trứng ", "Hành"));

        PhotoFlowViewModel.State result = viewModel.state().getValue();
        assertEquals(PhotoFlowViewModel.Screen.CONFIRM, result.screen());
        assertEquals(List.of("Trứng", "Cà chua", "Hành"), result.ingredients());
    }

    @Test
    public void retryReusesEachImageIdempotencyKey() {
        FakeGateway gateway = new FakeGateway();
        PhotoFlowViewModel viewModel = viewModel(new FakePreparer(), gateway);
        viewModel.select(List.of(uri(1), uri(2)));
        viewModel.recognize();
        UUID firstKey = gateway.requests.get(0).key;
        gateway.succeed(0, List.of("Trứng"));
        UUID secondKey = gateway.requests.get(1).key;
        assertNotEquals(firstKey, secondKey);
        gateway.fail(1);

        viewModel.retry();
        assertEquals(firstKey, gateway.requests.get(2).key);
        gateway.succeed(2, List.of("Trứng"));
        assertEquals(secondKey, gateway.requests.get(3).key);
    }

    @Test
    public void retryAfterStoredUpstreamFailureUsesNewKeyForFailedImage() {
        FakeGateway gateway = new FakeGateway();
        PhotoFlowViewModel viewModel = viewModel(new FakePreparer(), gateway);
        viewModel.select(List.of(uri(1), uri(2)));
        viewModel.recognize();
        UUID firstKey = gateway.requests.get(0).key;
        gateway.succeed(0, List.of("Trứng"));
        UUID failedKey = gateway.requests.get(1).key;
        gateway.failUpstream(1);

        viewModel.recognize();
        assertEquals(firstKey, gateway.requests.get(2).key);
        gateway.succeed(2, List.of("Trứng"));
        assertNotEquals(failedKey, gateway.requests.get(3).key);
    }

    @Test
    public void removeDeletesBatchAndIgnoresStaleCallback() {
        FakePreparer preparer = new FakePreparer();
        FakeGateway gateway = new FakeGateway();
        PhotoFlowViewModel viewModel = viewModel(preparer, gateway);
        viewModel.select(List.of(uri(1), uri(2)));
        viewModel.recognize();

        viewModel.remove();
        gateway.succeed(0, List.of("Không được dùng"));

        assertEquals(PhotoFlowViewModel.Screen.IDLE, viewModel.state().getValue().screen());
        assertEquals(2, preparer.deleted.size());
    }

    @Test
    public void preparationFailureDeletesCompletedImages() {
        FakePreparer preparer = new FakePreparer();
        preparer.failAt = 2;
        PhotoFlowViewModel viewModel = viewModel(preparer, new FakeGateway());

        viewModel.select(List.of(uri(1), uri(2), uri(3)));

        assertEquals(PhotoFlowViewModel.Screen.ERROR, viewModel.state().getValue().screen());
        assertEquals(1, preparer.deleted.size());
        assertEquals(0, viewModel.state().getValue().images().size());
    }

    @Test
    public void selectionIsLimitedToFiveImages() {
        FakePreparer preparer = new FakePreparer();
        PhotoFlowViewModel viewModel = viewModel(preparer, new FakeGateway());

        viewModel.select(List.of(uri(1), uri(2), uri(3), uri(4), uri(5), uri(6)));

        assertEquals(PhotoFlowViewModel.MAX_IMAGES, preparer.prepareCount);
        assertEquals(PhotoFlowViewModel.MAX_IMAGES,
                viewModel.state().getValue().images().size());
    }

    private static PhotoFlowViewModel viewModel(
            ImagePreparationGateway preparer,
            RecognitionGateway gateway) {
        return new PhotoFlowViewModel(preparer, gateway, Runnable::run, Runnable::run);
    }

    private static Uri uri(int index) {
        return Uri.parse("content://test/image-" + index);
    }

    private static final class FakePreparer implements ImagePreparationGateway {
        private final List<PreparedImage> deleted = new ArrayList<>();
        private int prepareCount;
        private int failAt = -1;

        @Override
        public PreparedImage prepare(Uri source) throws IOException {
            prepareCount++;
            if (prepareCount == failAt) throw new IOException("invalid image");
            return new PreparedImage(
                    new File("image-" + prepareCount + ".jpg"), "image/jpeg", 640, 480);
        }

        @Override
        public void delete(PreparedImage image) {
            deleted.add(image);
        }
    }

    private static final class FakeGateway implements RecognitionGateway {
        private final List<Request> requests = new ArrayList<>();

        @Override
        public void recognize(
                File file,
                String mimeType,
                UUID idempotencyKey,
                Callback callback) {
            requests.add(new Request(idempotencyKey, callback));
        }

        void succeed(int index, List<String> ingredients) {
            requests.get(index).callback.onSuccess(
                    new Result(UUID.randomUUID(), ingredients));
        }

        void fail(int index) {
            requests.get(index).callback.onError(
                    new Failure("NETWORK_ERROR", "network", null, true));
        }

        void failUpstream(int index) {
            requests.get(index).callback.onError(new Failure(
                    "AI_UPSTREAM_ERROR", "temporarily unavailable",
                    UUID.randomUUID().toString(), false));
        }

        @Override public void cancel() {}
        @Override public void close() {}

        private record Request(UUID key, Callback callback) {}
    }
}
