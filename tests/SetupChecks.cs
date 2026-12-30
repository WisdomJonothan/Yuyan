using System;

namespace Yuyan;

// Exercise installation retries without touching a real Windows profile.
internal static class SetupChecks
{
    private static void Check(int readyAfter, int failedEnables, int expectedEnables, int expectedPolls, bool expected)
    {
        int enables=0,polls=0,elapsed=0;
        int Run(string command)
        {
            if(command=="--enable")return ++enables<=failedEnables ? 1 : 0;
            if(command!="--status")throw new Exception(command);
            polls++;
            return enables>failedEnables && polls>=readyAfter ? 0 : 1;
        }
        bool ok=Setup.EnableProfile(Run,ms=>elapsed+=ms);
        if(ok!=expected || enables!=expectedEnables || polls!=expectedPolls || elapsed!=expectedPolls*250)
            throw new Exception($"unexpected result {ok}, retries={enables}, checks={polls}");
    }
    public static void Main()
    {
        Check(1,0,1,1,true);
        Check(4,0,1,4,true);
        Check(1,1,2,5,true);
        Check(1,2,3,13,true);
        Check(24,0,3,24,true);
        Check(25,0,3,24,false);
        Check(1,3,3,24,false);
        Console.WriteLine("7 installer retry checks passed.");
    }
}
