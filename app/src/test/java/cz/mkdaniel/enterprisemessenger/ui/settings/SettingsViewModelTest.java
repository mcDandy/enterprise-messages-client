package cz.mkdaniel.enterprisemessenger.ui.settings;

import org.junit.Test;

import static org.junit.Assert.assertEquals;

/**
 * Verifies the initial settings-screen state exposed by the ViewModel.
 */
public class SettingsViewModelTest {

    @Test
    public void exposesInitialSettingsText() {
        SettingsViewModel viewModel = new SettingsViewModel();

        assertEquals("This is settings fragment", viewModel.getText().getValue());
    }
}
