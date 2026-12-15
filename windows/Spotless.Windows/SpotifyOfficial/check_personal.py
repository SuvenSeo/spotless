"""Package-free synthetic tests for ticketing, SDK authorization/transport and evidence boundaries."""
from pathlib import Path
from tempfile import TemporaryDirectory
import os
import shutil
import subprocess
folder = Path(__file__).resolve().parent
core = folder.parents[1] / "Spotless.Core"
with TemporaryDirectory(prefix="spotify-personal-fixtures-") as tmp:
    p = Path(tmp)
    for file in [*folder.glob("*.cs"), core/"SpotifyLibraryModels.cs", core/"SpotifyLibraryPages.cs"]:
        shutil.copyfile(file, p/file.name)
    (p/"NuGet.Config").write_text("<configuration><packageSources><clear /></packageSources></configuration>")
    (p/"PrivateCheck.csproj").write_text("""<Project Sdk="Microsoft.NET.Sdk"><PropertyGroup>
<OutputType>Exe</OutputType><TargetFramework>net8.0</TargetFramework><ImplicitUsings>enable</ImplicitUsings>
<Nullable>enable</Nullable><TreatWarningsAsErrors>true</TreatWarningsAsErrors><CheckForOverflowUnderflow>true</CheckForOverflowUnderflow>
<DefineConstants>SPOTIFY_PERSONAL_FIXTURE</DefineConstants></PropertyGroup></Project>""")
    env=dict(os.environ,DOTNET_CLI_TELEMETRY_OPTOUT="1",DOTNET_NOLOGO="1",DOTNET_CLI_HOME=tmp,DOTNET_GENERATE_ASPNET_CERTIFICATE="false")
    subprocess.run(["dotnet","run","-c","Release","-p:UseSharedCompilation=false"],cwd=p,env=env,check=True)
