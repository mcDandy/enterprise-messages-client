package cz.mkdaniel.enterprisemessenger.ui.settings;

import androidx.arch.core.executor.testing.InstantTaskExecutorRule;
import androidx.lifecycle.Observer;

import org.junit.Rule;
import org.junit.Test;

import java.util.concurrent.atomic.AtomicReference;

import static org.junit.Assert.assertEquals;

/**
 * Verifies the initial settings-screen state exposed by the ViewModel.
 */
public class SettingsViewModelTest {

    @Rule
    public final InstantTaskExecutorRule instantTaskExecutorRule = new InstantTaskExecutorRule();

    @Test
    public void exposesInitialSettingsText() {
        SettingsViewModel viewModel = new SettingsViewModel();

        assertEquals("This is settings fragment", viewModel.getText().getValue());
    }

    @Test
    public void deliversInitialTextToObservers() {
        SettingsViewModel viewModel = new SettingsViewModel();
        AtomicReference<String> observedText = new AtomicReference<>();
        Observer<String> observer = observedText::set;

        viewModel.getText().observeForever(observer);

        assertEquals("This is settings fragment", observedText.get());
        viewModel.getText().removeObserver(observer);
    }
}
