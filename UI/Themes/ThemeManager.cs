using System;
using System.Linq;
using System.Windows;

namespace NestFlowCnc.UI.Themes;

public static class ThemeManager
{
    public static bool IsDarkTheme { get; private set; } = true;

    public static event EventHandler? ThemeChanged;

    public static void ApplyTheme(bool dark)
    {
        IsDarkTheme = dark;
        var app = Application.Current;
        if (app == null) return;

        string targetUri = dark
            ? "UI/Themes/DarkTheme.xaml"
            : "UI/Themes/LightTheme.xaml";

        var merged = app.Resources.MergedDictionaries;
        var existing = merged.FirstOrDefault(d =>
            d.Source != null &&
            (d.Source.OriginalString.Contains("DarkTheme.xaml", StringComparison.OrdinalIgnoreCase) ||
             d.Source.OriginalString.Contains("LightTheme.xaml", StringComparison.OrdinalIgnoreCase)));

        var newDict = new ResourceDictionary
        {
            Source = new Uri(targetUri, UriKind.Relative)
        };

        if (existing != null)
        {
            int idx = merged.IndexOf(existing);
            merged[idx] = newDict;
        }
        else
        {
            merged.Add(newDict);
        }

        ThemeChanged?.Invoke(null, EventArgs.Empty);
    }
}
