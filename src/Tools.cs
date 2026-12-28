using System;
using System.Collections.Generic;
using System.Globalization;
using System.Linq;
using System.Text;

namespace Yuyan;

// V mode deliberately implements only decimal arithmetic, with no scripting,
// function calls or access to the host's environment.
internal static class Tools
{
    private const string Normal = "零一二三四五六七八九";
    private const string Money = "零壹贰叁肆伍陆柒捌玖";
    private static string Chinese(ulong n, bool money)
    {
        if (n == 0) return "零";
        string digits = money ? Money : Normal;
        string units = money ? " 拾佰仟" : " 十百千";
        string high = " 万亿兆京";
        string text = n.ToString(CultureInfo.InvariantCulture);
        var output = new StringBuilder();
        bool zero = false, group = false;
        for (int i = 0; i < text.Length; i++)
        {
            int value = text[i] - '0';
            int place = text.Length - 1 - i;
            if (value == 0) zero = output.Length > 0;
            else
            {
                if (zero) output.Append(digits[0]);
                if (money || value != 1 || output.Length > 0 || place % 4 != 1) output.Append(digits[value]);
                if (place % 4 != 0) output.Append(units[place%4]);
                group = true;
                zero = false;
            }
            if (place % 4 == 0)
            {
                if (group && place != 0) output.Append(high[place/4]);
                group = false;
            }
        }
        return output.ToString();
    }

    internal static List<string> Convert(string input)
    {
        var values = new List<string>();
        if (input.Length < 1 || input.Length > 48) return values;
        var culture = CultureInfo.InvariantCulture;
        if (input[0] == 'u' && input.Length >= 3 && input.Length <= 7 &&
            int.TryParse(input.Substring(1),NumberStyles.HexNumber,culture,out int cp) &&
            cp >= 32 && cp <= 0x10ffff && (cp < 0xd800 || cp > 0xdfff))
        {
            string ch = char.ConvertFromUtf32(cp);
            var category = CharUnicodeInfo.GetUnicodeCategory(ch,0);
            if (category != UnicodeCategory.Control && category != UnicodeCategory.Format &&
                category != UnicodeCategory.LineSeparator && category != UnicodeCategory.ParagraphSeparator)
                values.Add(ch);
            return values;
        }
        if (input.Length == 8 && DateTime.TryParseExact(input, "yyyyMMdd", culture, DateTimeStyles.None, out var date))
        {
            values.Add(date.ToString("yyyy年M月d日",culture));
            values.Add(date.ToString("yyyy-MM-dd",culture));
            values.Add(date.ToString("dddd",CultureInfo.GetCultureInfo("zh-CN")));
        }
        var parts = input.Split('.');
        if (parts.Length <= 2 && ulong.TryParse(parts[0],NumberStyles.None,culture,out ulong n) &&
            (parts.Length == 1 || parts[1].Length > 0 && parts[1].All(c=>c>='0' && c<='9')))
        {
            var decimalPart = parts.Length == 1 ? "" : parts[1];
            string cn = Chinese(n,false);
            if (decimalPart.Length>0) cn += "点"+new string(decimalPart.Select(c=>Normal[c-'0']).ToArray());
            values.Add(cn);
            if (decimalPart.Length<=2)
            {
                var frac = decimalPart.PadRight(2,'0');
                int jiao = frac[0]-'0', fen = frac[1]-'0';
                string value = Chinese(n,true)+"元";
                if (jiao>0) value += Money[jiao]+"角";
                if (fen>0) value += (jiao==0 && n>0 ? "零" : "") + Money[fen] + "分";
                else if (jiao==0) value+="整";
                values.Add(value);
            }
            if (decimalPart.Length==0)
                values.Add(new string(input.Select(c=>"〇一二三四五六七八九"[c-'0']).ToArray()));
            return values.Distinct().ToList();
        }
        try
        {
            var parser = new Arithmetic(input);
            decimal result = parser.Expression();
            if (parser.Done)
            {
                string value = result.ToString("0.################",culture);
                values.Add(value);
                values.Add(input+"="+value);
            }
        }
        catch (Exception e) when (e is FormatException || e is OverflowException || e is DivideByZeroException) { }
        return values;
    }

    private sealed class Arithmetic
    {
        private readonly string s;
        private int index;
        internal Arithmetic(string source) { s=source; }
        internal bool Done => index==s.Length;
        private bool Match(char c)
        {
            if (Done || s[index]!=c) return false;
            index++; return true;
        }
        private decimal Factor()
        {
            if (Match('-')) return -Factor();
            if (Match('+')) return Factor();
            if (Match('('))
            {
                decimal value=Expression();
                if (!Match(')')) throw new FormatException();
                return value;
            }
            int start=index;
            while (!Done && ((s[index]>='0' && s[index]<='9') || s[index]=='.')) index++;
            if (index==start) throw new FormatException();
            return decimal.Parse(s.Substring(start,index-start),NumberStyles.AllowDecimalPoint,CultureInfo.InvariantCulture);
        }
        private decimal Term()
        {
            decimal left=Factor();
            for (;;)
            {
                if (Match('*')||Match('x')) left*=Factor();
                else if (Match('/')) left/=Factor();
                else if (Match('%')) left%=Factor();
                else return left;
            }
        }
        internal decimal Expression()
        {
            decimal left=Term();
            for (;;)
            {
                if (Match('+')) left+=Term();
                else if (Match('-')) left-=Term();
                else return left;
            }
        }
    }
}
