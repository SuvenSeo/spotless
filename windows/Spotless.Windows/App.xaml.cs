using System;
using System.Diagnostics;
using System.IO;
using System.Linq;
using System.Runtime.CompilerServices;
using Microsoft.UI.Xaml;

namespace Spotless.Windows;

public partial class App : Application
{
    private Window? _window;
    public App()
    {
        StartupTrace.Mark("app:construct");
        UnhandledException += (_, e) => StartupTrace.Mark("xaml:unhandled", e.Exception);
        try
        {
            InitializeComponent();
            StartupTrace.Mark("app:xaml-ready");
        }
        catch(Exception e)
        {
            StartupTrace.Mark("app:xaml-failed", e);
            throw;
        }
    }

    protected override void OnLaunched(LaunchActivatedEventArgs args)
    {
        StartupTrace.Mark("app:launch");
        try
        {
#if SPOTLESS_SPOTIFY_RUNTIME_PROBE
            if (Environment.GetCommandLineArgs().Contains("--spotify-runtime-check", StringComparer.Ordinal))
            {
                _window = new SpotifyOfficial.SpotifyRuntimeWindow();
                _window.Activate();
                return;
            }
#endif
            _window=new MainWindow();
            StartupTrace.Mark("app:window-constructed");
            _window.Activate();
            StartupTrace.Mark("app:activated");
        }
        catch(Exception e)
        {
            StartupTrace.Mark("app:launch-failed",e);
            throw;
        }
    }
}

/// <summary>Opt-in installed CI smoke breadcrumbs. Never reads the library, arguments, or account data into the log.</summary>
internal static class StartupTrace
{
    private static readonly string? Evidence=GetPath();

#pragma warning disable CA2255 // Records a breadcrumb before WinUI's generated Main reaches Application.Start.
    [ModuleInitializer]
    internal static void ManagedEntry()
    {
        if(Evidence is null)return;
        Mark("managed:entry; app-pri=" + File.Exists(Path.Combine(AppContext.BaseDirectory,"Spotless.Windows.pri")) +
             "; resources-pri=" + File.Exists(Path.Combine(AppContext.BaseDirectory,"resources.pri")) +
             "; app-xbf=" + File.Exists(Path.Combine(AppContext.BaseDirectory,"App.xbf")));
        AppDomain.CurrentDomain.UnhandledException+=(_,err)=>Mark("managed:unhandled",err.ExceptionObject as Exception);
    }
#pragma warning restore CA2255

    private static string? GetPath()
    {
        var temp=Environment.GetEnvironmentVariable("RUNNER_TEMP");
        if (Environment.GetEnvironmentVariable("GITHUB_ACTIONS")!="true" ||
            Environment.GetEnvironmentVariable("SPOTLESS_CI_SMOKE")!="1" ||
            string.IsNullOrWhiteSpace(temp) || !Path.IsPathFullyQualified(temp) ||
            !Environment.GetCommandLineArgs().Contains("--smoke-test",StringComparer.Ordinal)) return null;
        return Path.Combine(temp,"SpotlessQA","evidence","startup.log");
    }

    public static void Mark(string stage,Exception? failure=null)
    {
        if(Evidence is null)return;
        try
        {
            Directory.CreateDirectory(Path.GetDirectoryName(Evidence)!);
            var line=DateTime.UtcNow.ToString("O")+" "+stage;
            if(failure is not null)
                line+="; HRESULT=0x"+unchecked((uint)failure.HResult).ToString("X8")+" "+failure;
            File.AppendAllText(Evidence,line+Environment.NewLine);
            Debug.WriteLine(line);
        }
        catch(IOException) {}
        catch(UnauthorizedAccessException) {}
    }

    public static void Optional(string stage,Action run)
    {
        try{ run(); }
        catch(Exception e) when(e is NotSupportedException or InvalidOperationException or ArgumentException or System.Runtime.InteropServices.COMException)
        { Mark(stage+":fallback",e); }
    }
}
