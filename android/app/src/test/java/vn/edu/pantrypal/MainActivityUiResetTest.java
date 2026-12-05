package vn.edu.pantrypal;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import android.view.LayoutInflater;
import android.view.View;
import android.view.ContextThemeWrapper;
import android.widget.TextView;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;

import vn.edu.pantrypal.databinding.ActivityMainBinding;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 35)
public final class MainActivityUiResetTest {
    @Test
    public void resetClearsAccountScopedInputAndRenderedResults() {
        ActivityMainBinding binding = ActivityMainBinding.inflate(
                LayoutInflater.from(new ContextThemeWrapper(
                        RuntimeEnvironment.getApplication(), R.style.Theme_PantryPalAI)));
        binding.ingredientsInput.setText("Trứng, cà chua");
        binding.servingsInput.setText("4");
        binding.confirmText.setText("confirm");
        binding.detailText.setText("secret detail");
        binding.resultList.addView(new TextView(RuntimeEnvironment.getApplication()));
        binding.resultsContainer.setVisibility(View.VISIBLE);

        MainActivity.resetSuggestionUi(binding);

        assertTrue(binding.ingredientsInput.getText().toString().isEmpty());
        assertEquals("2", binding.servingsInput.getText().toString());
        assertTrue(binding.confirmText.getText().toString().isEmpty());
        assertTrue(binding.detailText.getText().toString().isEmpty());
        assertEquals(0, binding.resultList.getChildCount());
        assertEquals(View.GONE, binding.resultsContainer.getVisibility());
        assertEquals(View.VISIBLE, binding.homeContainer.getVisibility());
    }
}
