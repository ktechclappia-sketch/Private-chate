using System.Reflection;
using Microsoft.Web.WebView2.Core;
using Microsoft.Web.WebView2.WinForms;

namespace PrivacyChatAdmin;

internal static class Program
{
    [STAThread]
    private static void Main()
    {
        ApplicationConfiguration.Initialize();
        Application.Run(new AdminWindow());
    }
}

internal sealed class AdminWindow : Form
{
    private const string AppOrigin = "https://privacy-chat-admin.local";
    private const string DashboardUrl = AppOrigin + "/index.html";
    private static readonly IReadOnlyDictionary<string, string> Assets = new Dictionary<string, string>
    {
        ["/index.html"] = "text/html; charset=utf-8",
        ["/admin.js"] = "text/javascript; charset=utf-8",
        ["/admin.css"] = "text/css; charset=utf-8",
        ["/privacy-chat-icon.png"] = "image/png"
    };

    private readonly WebView2 dashboard = new() { Dock = DockStyle.Fill };

    private bool fullscreen;

    public AdminWindow()
    {
        Text = "Privacy Chat Admin";
        ClientSize = new Size(1150, 760);
        MinimumSize = new Size(680, 480);
        StartPosition = FormStartPosition.CenterScreen;
        Controls.Add(dashboard);
        Shown += StartDashboard;
    }

    private void SetFullScreen(bool enabled)
    {
        if (fullscreen == enabled) return;
        var monitor = Screen.FromControl(this);
        WindowState = FormWindowState.Normal;
        FormBorderStyle = enabled ? FormBorderStyle.None : FormBorderStyle.Sizable;
        if (enabled) Bounds = monitor.Bounds;
        else WindowState = FormWindowState.Maximized;
        fullscreen = enabled;
    }

    private void HandleWindowCommand(object? sender, CoreWebView2WebMessageReceivedEventArgs e)
    {
        if (e.Source != DashboardUrl) return;
        switch (e.WebMessageAsJson)
        {
            case "\"toggle-fullscreen\"":
                SetFullScreen(!fullscreen);
                break;
            case "\"exit-fullscreen\"":
                SetFullScreen(false);
                break;
        }
    }

    private async void StartDashboard(object? sender, EventArgs args)
    {
        SetFullScreen(true);
        try
        {
            string profilePath = Path.Combine(
                Environment.GetFolderPath(Environment.SpecialFolder.LocalApplicationData),
                "PrivacyChat", "AdminWebView");
            var environment = await CoreWebView2Environment.CreateAsync(userDataFolder: profilePath);
            if (IsDisposed || Disposing) return;

            await dashboard.EnsureCoreWebView2Async(environment);
            if (IsDisposed || Disposing) return;

            var webView = dashboard.CoreWebView2;
            webView.Settings.AreHostObjectsAllowed = false;
            webView.Settings.IsWebMessageEnabled = true;
            webView.WebMessageReceived += HandleWindowCommand;
            webView.Settings.AreDevToolsEnabled = false;
            webView.Settings.IsPasswordAutosaveEnabled = false;
            webView.Settings.IsGeneralAutofillEnabled = false;
            webView.NavigationStarting += (_, e) => e.Cancel = e.Uri != DashboardUrl;
            webView.FrameNavigationStarting += (_, e) => e.Cancel = true;
            webView.NewWindowRequested += (_, e) => e.Handled = true;
            webView.PermissionRequested += (_, e) => e.State = CoreWebView2PermissionState.Deny;
            webView.AddWebResourceRequestedFilter(AppOrigin + "/*", CoreWebView2WebResourceContext.All);
            webView.WebResourceRequested += ServeAsset;
            webView.Navigate(DashboardUrl);
        }
        catch (Exception error)
        {
            if (IsDisposed || Disposing) return;
            string message = error is WebView2RuntimeNotFoundException
                ? "Install the Microsoft Edge WebView2 Runtime and open Privacy Chat Admin again."
                : "Privacy Chat Admin could not open. " + error.Message;
            MessageBox.Show(this, message, Text, MessageBoxButtons.OK, MessageBoxIcon.Error);
            Close();
        }
    }

    private void ServeAsset(object? sender, CoreWebView2WebResourceRequestedEventArgs e)
    {
        var environment = dashboard.CoreWebView2.Environment;
        var uri = new Uri(e.Request.Uri);
        if (!Assets.TryGetValue(uri.AbsolutePath, out string? mimeType))
        {
            e.Response = environment.CreateWebResourceResponse(null, 404, "Not Found", "");
            return;
        }

        var content = Assembly.GetExecutingAssembly()
            .GetManifestResourceStream("AdminAssets." + uri.AbsolutePath[1..]);
        if (content is null)
        {
            e.Response = environment.CreateWebResourceResponse(null, 404, "Not Found", "");
            return;
        }

        e.Response = environment.CreateWebResourceResponse(
            content, 200, "OK", "Content-Type: " + mimeType + "\r\nCache-Control: no-store");
    }
}
