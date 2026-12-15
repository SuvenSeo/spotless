"""Build and run only the package-free fake-HTTP Spotify contract, with no connection to Spotify."""
from pathlib import Path
from tempfile import TemporaryDirectory
import os
import shutil
import subprocess

source = Path(__file__).resolve().parent
core = source.parents[1] / "Spotless.Core"
with TemporaryDirectory(prefix="spotify-official-fixtures-") as scratch:
    p = Path(scratch)
    for f in [*source.glob("*.cs"), core / "SpotifyLibraryModels.cs", core / "SpotifyLibraryPages.cs"]:
        shutil.copyfile(f, p / f.name)
    (p / "NuGet.Config").write_text("<configuration><packageSources><clear /></packageSources></configuration>")
    (p / "Offline.csproj").write_text("""<Project Sdk="Microsoft.NET.Sdk"><PropertyGroup>
      <OutputType>Exe</OutputType><TargetFramework>net8.0</TargetFramework>
      <ImplicitUsings>enable</ImplicitUsings><Nullable>enable</Nullable>
      <TreatWarningsAsErrors>true</TreatWarningsAsErrors><CheckForOverflowUnderflow>true</CheckForOverflowUnderflow>
      <DefineConstants>SPOTIFY_OFFICIAL_OFFLINE</DefineConstants>
    </PropertyGroup></Project>""")
    env = dict(os.environ, DOTNET_CLI_TELEMETRY_OPTOUT="1", DOTNET_NOLOGO="1",
               DOTNET_CLI_HOME=scratch, DOTNET_GENERATE_ASPNET_CERTIFICATE="false")
    subprocess.run(["dotnet", "run", "-c", "Release", "-p:UseSharedCompilation=false"], cwd=p, env=env, check=True)
