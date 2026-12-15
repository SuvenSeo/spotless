using Spotless.Windows;

int count=0;
void Check(bool okay,string detail)
{
    count++;
    if(!okay)throw new InvalidOperationException(detail);
}
foreach(var allow in new[]{false,true})
foreach(var enabled in new[]{false,true})
foreach(var hover in new[]{false,true})
foreach(var press in new[]{false,true})
{
    var expected=!allow||!enabled?FeedbackPhase.Rest:press?FeedbackPhase.Press:hover?FeedbackPhase.Hover:FeedbackPhase.Rest;
    Check(ButtonMotionPolicy.Phase(allow,enabled,hover,press)==expected,"Native press outranks hover, preference outranks input.");
}
foreach(var role in Enum.GetValues<ButtonFeel>())
foreach(var phase in Enum.GetValues<FeedbackPhase>())
{
    var unknown=ButtonMotionPolicy.Pose(role,phase,double.NaN);
    Check(unknown.Scale==1 && ButtonMotionPolicy.Pose(role,phase,0).Scale==1,"Missing layout is inert.");
    for(int width=1;width<=2400;width++)
    {
        var p=ButtonMotionPolicy.Pose(role,phase,width);
        var edge=Math.Abs(p.Scale-1)*width/2;
        Check(p.Milliseconds is >=70 and <=130&&edge<=2.301,"Feedback duration and geometry are bounded.");
        Check(phase==FeedbackPhase.Rest?p.Scale==1:
            phase==FeedbackPhase.Press?p.Scale<1:
            role==ButtonFeel.Action?p.Scale<1:p.Scale>1,"Feedback layers are distinct and terminate at rest.");
    }
}

var owner=new FeedbackOwnership<object>();
var rng=new Random(7162);
var pending=new List<object>();
for(int i=0;i<40_000;i++)
{
    switch(rng.Next(5))
    {
        case 0: pending.Add(owner.Swap(new object())??new object());break;
        case 1: owner.Swap(null);break;
        case 2:
            if(pending.Count>0)
            {
                var older=pending[^1];pending.RemoveAt(pending.Count-1);
                Check(!owner.Is(older),"Late completion cannot reset a replacement.");
            }
            break;
        case 3:
            if(owner.Current is { } current)Check(owner.Is(current),"Exact owner remains authoritative.");
            break;
        case 4:
            Check(owner.Swap(null) is not { } old||!owner.Is(old),"Cancel drops authority immediately.");
            break;
    }
}
Check(owner.Swap(null) is not { } final||!owner.Is(final),"No stale final authority.");
Console.WriteLine($"{count:N0} exact button policy and ownership assertions passed; 40,000 interrupt/retarget stress operations.");
