package vn.edu.pantrypal.data.remote;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertThrows;

import com.squareup.moshi.JsonAdapter;
import com.squareup.moshi.Moshi;

import org.junit.Test;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;

public final class SuggestionFixtureParityTest {
    private final SuggestionContractMapper mapper = new SuggestionContractMapper();
    private final JsonAdapter<SuggestionModels.Response> adapter = new Moshi.Builder()
            .build()
            .adapter(SuggestionModels.Response.class)
            .failOnUnknown();

    @Test
    public void acceptsSharedValidSuggestionResponse() throws IOException {
        SuggestionModels.Response response = adapter.fromJson(resource("valid/suggestion_response.json"));
        SuggestionModels.Request request = mapper.request(List.of("Trứng", "Cà chua"), 2, 3);

        assertEquals(1, mapper.response(request, response, response.requestId).recipes().size());
    }

    @Test
    public void rejectsSharedNonContiguousStepFixture() throws IOException {
        SuggestionModels.Response response = adapter.fromJson(
                resource("invalid/suggestion_response_non_contiguous_steps.json"));
        SuggestionModels.Request request = mapper.request(List.of("Trứng"), 2, 3);

        assertThrows(IllegalArgumentException.class,
                () -> mapper.response(request, response, response.requestId));
    }

    private static String resource(String name) throws IOException {
        try (InputStream stream = SuggestionFixtureParityTest.class.getClassLoader()
                .getResourceAsStream(name)) {
            if (stream == null) {
                throw new IOException("Missing fixture " + name);
            }
            return new String(stream.readAllBytes(), StandardCharsets.UTF_8);
        }
    }
}
