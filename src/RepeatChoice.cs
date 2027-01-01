using System.Collections.Generic;

namespace Yuyan;

internal sealed partial class Engine
{
    // These are unconfirmed explicit choices. Never persist or consult them
    // while ranking. A different choice for this spelling replaces the first.
    private readonly Dictionary<string,string> pendingChoices=new();

    private bool AcceptPreference(string code,string word)
    {
        if(!settings.RepeatChoice)return true;
        if(Private || (!settings.Remember && !settings.Learn) || code.Length<2 || code.Length>24 ||
           word.Length<1 || word.Length>(settings.Remember?8:4))return false;
        string key=settings.Scheme+"/"+code;
        if(pendingChoices.TryGetValue(key,out string previous) && previous==word)
        {
            pendingChoices.Remove(key);
            return true;
        }
        if(pendingChoices.Count>=64 && !pendingChoices.ContainsKey(key))pendingChoices.Clear();
        pendingChoices[key]=word;
        return false;
    }
}
