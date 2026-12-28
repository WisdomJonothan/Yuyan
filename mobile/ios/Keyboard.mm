#import <UIKit/UIKit.h>
#include "Decoder.hpp"
#include <memory>

static NSString *stringOf(const std::string &s) {
    return [NSString stringWithUTF8String:s.c_str()] ?: @"";
}
static NSData *asset(NSString *name) {
    NSURL *url=[NSBundle.mainBundle URLForResource:name withExtension:nil];
    return url ? [NSData dataWithContentsOfURL:url options:NSDataReadingMappedAlways error:nil] : nil;
}
static UIColor *teal(void) {
    return [UIColor colorWithRed:0.02 green:0.45 blue:0.41 alpha:1];
}
static void clearStack(UIStackView *s) {
    for (UIView *v in s.arrangedSubviews) [v removeFromSuperview];
}

typedef NS_ENUM(NSInteger, YYPage) { YYType, YYNumber, YYSymbol, YYEmoji, YYSettings, YYExpand };
@interface YuyanKeyboard : UIInputViewController
@end

@implementation YuyanKeyboard {
    NSArray<NSData *> *_assets;
    std::unique_ptr<yuyan::Decoder> _decoder;
    std::vector<yuyan::Candidate> _choices;
    std::string _code,_filter,_previous;
    UIStackView *_strip,*_body;
    NSLayoutConstraint *_height;
    YYPage _page;
    BOOL _nine,_latin,_upper,_private,_large,_caps,_noSuggestions,_sensitive;
    NSTimer *_repeater;
    NSInteger _hour;
    NSDate *_lastShift;
    NSString *_document;
}

- (void)viewDidLoad {
    [super viewDidLoad];
    NSUserDefaults *prefs=NSUserDefaults.standardUserDefaults;
    _nine=[prefs boolForKey:@"nine"];
    _private=[prefs boolForKey:@"private"];
    _large=[prefs boolForKey:@"large"];
    _noSuggestions=[prefs boolForKey:@"noSuggestions"];
    _strip=[UIStackView new]; _strip.axis=UILayoutConstraintAxisVertical;
    _body=[UIStackView new]; _body.axis=UILayoutConstraintAxisVertical;
    _body.distribution=UIStackViewDistributionFillEqually;
    _body.spacing=6;
    UIStackView *layout=[[UIStackView alloc] initWithArrangedSubviews:@[_strip,_body]];
    layout.axis=UILayoutConstraintAxisVertical;
    layout.spacing=5;
    layout.translatesAutoresizingMaskIntoConstraints=NO;
    self.view.backgroundColor=UIColor.systemGroupedBackgroundColor;
    [self.view addSubview:layout];
    UILayoutGuide *guide=self.view.safeAreaLayoutGuide;
    [NSLayoutConstraint activateConstraints:@[
        [layout.topAnchor constraintEqualToAnchor:guide.topAnchor constant:3],
        [layout.leadingAnchor constraintEqualToAnchor:guide.leadingAnchor constant:3],
        [layout.trailingAnchor constraintEqualToAnchor:guide.trailingAnchor constant:-3],
        [layout.bottomAnchor constraintEqualToAnchor:guide.bottomAnchor constant:-5]
    ]];
    NSArray *names=@[@"pinyin.yym",@"joins.bin",@"syllables.txt",@"follow.tsv",@"qwen-context.tsv",@"symbols.tsv"];
    NSMutableArray *blocks=[NSMutableArray array];
    for(NSString *name in names) {
        NSData *block=asset(name);
        if(!block.length)break;
        [blocks addObject:block];
    }
    _assets=blocks.copy;
    if(_assets.count==names.count) {
        auto bytes=[](NSData *d){return yuyan::View(static_cast<const char *>(d.bytes),d.length);};
        try {
            _decoder=std::make_unique<yuyan::Decoder>(bytes(_assets[0]),bytes(_assets[1]),
                bytes(_assets[2]),bytes(_assets[3]),bytes(_assets[4]),bytes(_assets[5]));
        }catch(const std::exception &) { _decoder.reset(); }
    }
}
- (void)viewWillAppear:(BOOL)animated {
    [super viewWillAppear:animated];
    if(!_height) {
        _height=[self.view.heightAnchor constraintEqualToConstant:270];
        _height.priority=999;
        _height.active=YES;
    }
    [self startField];
}
- (void)viewWillLayoutSubviews {
    [super viewWillLayoutSubviews];
    CGFloat next=self.traitCollection.verticalSizeClass==UIUserInterfaceSizeClassCompact ? 197 : (_large?316:273);
    if(!_code.empty())next+=24;
    if(_height.constant!=next)_height.constant=next;
}
- (void)viewWillDisappear:(BOOL)animated {
    [self stopDelete];[self reset];
    [super viewWillDisappear:animated];
}
- (void)didReceiveMemoryWarning {
    [super didReceiveMemoryWarning];
    if(_decoder) _decoder->releaseCache();
}
- (void)textDidChange:(id<UITextInput>)input {
    [super textDidChange:input];
    if(!self.isViewLoaded || !_height)return;
    if(![self.textDocumentProxy.documentIdentifier.UUIDString isEqualToString:_document] ||
       self.textDocumentProxy.isSecureTextEntry!=_sensitive) [self startField];
}
- (void)startField {
    [self reset];
    _document=self.textDocumentProxy.documentIdentifier.UUIDString;
    _sensitive=self.textDocumentProxy.isSecureTextEntry;
    UIKeyboardType type=self.textDocumentProxy.keyboardType;
    _latin=_sensitive || !_decoder || type==UIKeyboardTypeEmailAddress || type==UIKeyboardTypeURL ||
           type==UIKeyboardTypeASCIICapable;
    _page=(type==UIKeyboardTypeNumberPad || type==UIKeyboardTypeDecimalPad ||
           type==UIKeyboardTypeNumbersAndPunctuation || type==UIKeyboardTypePhonePad)?YYNumber:YYType;
    _upper=_caps=NO;
    [self render];
}
- (void)reset {
    _code.clear(); _filter.clear(); _previous.clear(); _choices.clear();
    if(_decoder)_decoder->clearPath();
    if(_page==YYExpand)_page=YYType;
}
- (UIButton *)button:(NSString *)title action:(NSString *)act size:(CGFloat)size kind:(NSInteger)kind {
    UIButton *b=[UIButton buttonWithType:UIButtonTypeSystem];
    b.accessibilityIdentifier=act;
    b.titleLabel.font=[UIFont systemFontOfSize:size weight:kind==2?UIFontWeightSemibold:UIFontWeightRegular];
    b.titleLabel.adjustsFontSizeToFitWidth=YES;
    b.titleLabel.minimumScaleFactor=.62;
    b.titleLabel.lineBreakMode=NSLineBreakByTruncatingTail;
    b.layer.cornerRadius=6;
    b.backgroundColor=kind==2?teal():(kind==1?UIColor.tertiarySystemFill:
                        (kind==3?UIColor.clearColor:UIColor.secondarySystemGroupedBackgroundColor));
    [b setTitle:title forState:UIControlStateNormal];
    [b setTitleColor:kind==2?UIColor.whiteColor:UIColor.labelColor forState:UIControlStateNormal];
    if([act isEqualToString:@"globe"]) {
        [b setImage:[UIImage systemImageNamed:@"globe"] forState:UIControlStateNormal];
        b.tintColor=UIColor.labelColor;b.accessibilityLabel=@"切换输入法";
        [b addTarget:self action:@selector(handleInputModeListFromView:withEvent:) forControlEvents:UIControlEventAllTouchEvents];
    }else if([act isEqualToString:@"back"]) {
        b.accessibilityLabel=@"删除";
        [b addTarget:self action:@selector(beginDelete) forControlEvents:UIControlEventTouchDown];
        [b addTarget:self action:@selector(stopDelete) forControlEvents:UIControlEventTouchUpInside|UIControlEventTouchUpOutside|UIControlEventTouchCancel|UIControlEventTouchDragExit];
    }else{
        [b addTarget:self action:@selector(tap:) forControlEvents:UIControlEventTouchUpInside];
    }
    return b;
}
- (UIStackView *)row {
    UIStackView *row=[UIStackView new];
    row.distribution=UIStackViewDistributionFillEqually;row.spacing=4;
    [_body addArrangedSubview:row];return row;
}
- (void)add:(UIStackView *)row title:(NSString *)title id:(NSString *)key {
    BOOL text=[key hasPrefix:@"type:"] || [key hasPrefix:@"literal:"] || [key hasPrefix:@"pick:"];
    NSInteger kind=([key isEqualToString:@"enter"] || [key isEqualToString:@"accept"])?2:(text?0:1);
    CGFloat size=title.length>1 ? (text?17:14) : 21;
    [row addArrangedSubview:[self button:title action:key size:size kind:kind]];
}
- (void)letters {
    NSArray *rows=@[@"qwertyuiop",@"asdfghjkl",@"zxcvbnm"];
    for(int i=0;i<3;i++) {
        UIStackView *r=[self row];
        if(i==1){r.layoutMarginsRelativeArrangement=YES;r.layoutMargins=UIEdgeInsetsMake(0,15,0,15);}
        if(i==2)[self add:r title:_latin?(_caps?@"⇪":_upper?@"⬆":@"⇧"):@"分词" id:_latin?@"shift":@"split"];
        NSString *line=rows[i];
        for(NSUInteger j=0;j<line.length;j++){
            NSString *s=[line substringWithRange:NSMakeRange(j,1)];
            if(_latin && _upper)s=s.uppercaseString;
            [self add:r title:s id:[@"type:" stringByAppendingString:s]];
        }
        if(i==2)[self add:r title:@"⌫" id:@"back"];
    }
}
- (void)keypad {
    NSArray *keys=@[@"分词",@"2 ABC",@"3 DEF",@"4 GHI",@"5 JKL",@"6 MNO",@"7 PQRS",@"8 TUV",@"9 WXYZ"];
    for(int i=0;i<3;i++){
        UIStackView *r=[self row];
        for(int j=0;j<3;j++){
            int n=i*3+j;
            [self add:r title:keys[n] id:n?[NSString stringWithFormat:@"type:%d",n+1]:@"split"];
        }
        [self add:r title:@[@"⌫",@"清空",@"确认"][i] id:@[@"back",@"clear",@"accept"][i]];
    }
}
- (NSString *)enterLabel {
    if(!_code.empty())return _nine?@"选词":@"原文";
    switch(self.textDocumentProxy.returnKeyType){
        case UIReturnKeyGo:return @"前往";
        case UIReturnKeyNext:return @"下一个";
        case UIReturnKeySearch:return @"搜索";
        case UIReturnKeySend:return @"发送";
        case UIReturnKeyDone:return @"完成";
        default:return @"换行";
    }
}
- (void)bottom {
    UIStackView *r=[self row];
    r.distribution=UIStackViewDistributionFill;
    NSArray *titles=@[@"",_page==YYType?@"123":@"返回",@"符",_latin?@",":@"，",_latin?@"Space":@"空格",_latin?@".":@"。",_latin?@"英":@"中",[self enterLabel]];
    NSArray *ids=@[@"globe",_page==YYType?@"num":@"home",@"mark",_latin?@"literal:,":@"literal:，",@"space",_latin?@"literal:.":@"literal:。",@"lang",@"enter"];
    double widths[]={1.1,1.22,.9,.85,2.85,.85,1,1.48};
    UIButton *unit=nil;
    for(int i=0;i<8;i++){
        UIButton *b=[self button:titles[i] action:ids[i] size:i==3||i==5?20:15 kind:i==7?2:(i==4?0:1)];
        [r addArrangedSubview:b];
        if(!unit)unit=b;
        else [b.widthAnchor constraintEqualToAnchor:unit.widthAnchor multiplier:widths[i]/widths[0]].active=YES;
        if(i==4) {
            UIPanGestureRecognizer *pan=[[UIPanGestureRecognizer alloc]initWithTarget:self action:@selector(pan:)];
            [b addGestureRecognizer:pan];
        }
        if(i==7)b.tag=431;
    }
}
- (void)pan:(UIPanGestureRecognizer *)sender {
    if(!_code.empty())return;
    CGFloat x=[sender translationInView:self.view].x;
    if(fabs(x)>=13) {
        _previous.clear();
        [self.textDocumentProxy adjustTextPositionByCharacterOffset:x<0?-1:1];
        [sender setTranslation:CGPointZero inView:self.view];
        [self renderStrip];
    }
}
- (void)renderKeys {
    [self stopDelete];clearStack(_body);
    if(_page==YYType) {
        if(!_latin && _nine)[self keypad];else [self letters];
    }else if(_page==YYExpand) {
        UIScrollView *scroll=[UIScrollView new];
        [_body addArrangedSubview:scroll];
        UIStackView *list=[UIStackView new];
        list.axis=UILayoutConstraintAxisVertical;list.spacing=4;
        list.translatesAutoresizingMaskIntoConstraints=NO;
        [scroll addSubview:list];
        [NSLayoutConstraint activateConstraints:@[
            [list.leadingAnchor constraintEqualToAnchor:scroll.contentLayoutGuide.leadingAnchor],
            [list.topAnchor constraintEqualToAnchor:scroll.contentLayoutGuide.topAnchor],
            [list.trailingAnchor constraintEqualToAnchor:scroll.contentLayoutGuide.trailingAnchor],
            [list.bottomAnchor constraintEqualToAnchor:scroll.contentLayoutGuide.bottomAnchor],
            [list.widthAnchor constraintEqualToAnchor:scroll.frameLayoutGuide.widthAnchor]
        ]];
        for(size_t i=0;i<_choices.size();) {
            UIStackView *r=[UIStackView new];r.spacing=4;r.distribution=UIStackViewDistributionFillEqually;
            [list addArrangedSubview:r];[r.heightAnchor constraintEqualToConstant:41].active=YES;
            size_t limit=_choices[i].text.size()>18?1:(_choices[i].text.size()>9?2:4);
            for(size_t j=0;j<limit && i<_choices.size();++j,++i) {
                [self add:r title:stringOf(_choices[i].text) id:[NSString stringWithFormat:@"pick:%zu",i]];
            }
        }
        return;
    }else if(_page==YYSettings) {
        UIStackView *r=[self row];
        [self add:r title:_private?@"隐私模式 开":@"隐私模式 关" id:@"privacy"];
        [self add:r title:_noSuggestions?@"联想 关":@"联想 开" id:@"suggest"];
        r=[self row];
        [self add:r title:_large?@"标准高度":@"加高键盘" id:@"large"];
        [self add:r title:@"清除本次记忆" id:@"forget"];
        r=[self row];
        [self add:r title:@"九键拼音" id:@"nine"];
        [self add:r title:@"26 键拼音" id:@"full"];
    }else{
        NSArray *rows=_page==YYNumber?@[@[@"1",@"2",@"3",@"+"],@[@"4",@"5",@"6",@"-"],@[@"7",@"8",@"9",@"0"]]:
          (_page==YYEmoji?@[@[@"😀",@"😄",@"😂",@"🤣",@"😊",@"🥰",@"😍"],
                           @[@"😅",@"😭",@"😢",@"😎",@"🤔",@"🙃",@"😴"],
                           @[@"👍",@"👏",@"💪",@"🙏",@"🌹",@"❤️",@"🎉"]]:
                          @[@[@"，",@"。",@"？",@"！",@"、",@"：",@"；",@"…"],
                            @[@"“",@"”",@"（",@"）",@"《",@"》",@"【",@"】"],
                            @[@"@",@"#",@"$",@"%",@"&",@"*",@"_",@"~"]]);
        for(int i=0;i<3;i++){
            UIStackView *r=[self row];
            for(NSString *s in rows[i])[self add:r title:s id:[@"literal:" stringByAppendingString:s]];
            [self add:r title:@[@"⌫",@"/",@"="][i] id:@[@"back",@"literal:/",@"literal:="][i]];
        }
    }
    [self bottom];
}
- (UIStackView *)scrollRow:(CGFloat)height {
    UIScrollView *scroll=[UIScrollView new];scroll.showsHorizontalScrollIndicator=NO;
    [_strip addArrangedSubview:scroll];[scroll.heightAnchor constraintEqualToConstant:height].active=YES;
    UIStackView *line=[UIStackView new];line.spacing=3;
    line.translatesAutoresizingMaskIntoConstraints=NO;
    [scroll addSubview:line];
    [NSLayoutConstraint activateConstraints:@[
        [line.topAnchor constraintEqualToAnchor:scroll.contentLayoutGuide.topAnchor],
        [line.bottomAnchor constraintEqualToAnchor:scroll.contentLayoutGuide.bottomAnchor],
        [line.leadingAnchor constraintEqualToAnchor:scroll.contentLayoutGuide.leadingAnchor],
        [line.trailingAnchor constraintEqualToAnchor:scroll.contentLayoutGuide.trailingAnchor],
        [line.heightAnchor constraintEqualToAnchor:scroll.frameLayoutGuide.heightAnchor]
    ]];
    return line;
}
- (void)chip:(UIStackView *)line text:(NSString *)label action:(NSString *)act primary:(BOOL)primary size:(CGFloat)size {
    UIButton *b=[self button:label action:act size:size kind:primary?2:3];
    CGFloat width=[label sizeWithAttributes:@{NSFontAttributeName:b.titleLabel.font}].width+20;
    [b.widthAnchor constraintEqualToConstant:MAX(40,ceil(width))].active=YES;
    [line addArrangedSubview:b];
}
- (void)renderStrip {
    [self.view setNeedsLayout];
    clearStack(_strip);
    _choices.clear();
    if(!_code.empty() && _decoder) {
        try {
            _choices=_decoder->lookup(_code,_filter,_previous,(int)_hour,!_private);
            UIStackView *pre=[self scrollRow:27];
            [self chip:pre text:@"×" action:@"clear" primary:NO size:19];
            NSString *py=stringOf(_code);
            if(_nine && !_choices.empty())py=[NSString stringWithFormat:@"%@  %@",py,
                    [stringOf(_choices.front().spelling) stringByReplacingOccurrencesOfString:@"'" withString:@" "]];
            [self chip:pre text:py action:@"unfilter" primary:NO size:14];
            if(_nine)for(const auto &s:_decoder->tones(_code)) {
                [self chip:pre text:stringOf(s) action:[@"tone:" stringByAppendingString:stringOf(s)] primary:_filter==s size:15];
            }
            UIStackView *line=[self scrollRow:39];
            if(!_choices.empty())[self chip:line text:_page==YYExpand?@"⌃":@"⌄" action:@"more" primary:NO size:18];
            for(size_t i=0;i<std::min(size_t(18),_choices.size());++i) {
                [self chip:line text:stringOf(_choices[i].text) action:[NSString stringWithFormat:@"pick:%zu",i] primary:i==0 size:19];
            }
            [self chip:line text:stringOf(_code) action:@"raw" primary:NO size:15];
        }catch(const std::exception &){
            _decoder.reset();_latin=YES;[self reset];[self renderStrip];[self renderKeys];return;
        }
    }else{
        UIStackView *line=[self scrollRow:42];
        if(!_previous.empty() && _decoder && !_private && !_noSuggestions) {
            auto links=_decoder->after(_previous);
            if(!links.empty()){
                [self chip:line text:@"×" action:@"clear" primary:NO size:18];
                for(auto &item:links)[self chip:line text:stringOf(item) action:[@"link:" stringByAppendingString:stringOf(item)] primary:NO size:18];
                return;
            }
        }
        if(!_decoder)[self chip:line text:@"词库不可用" action:@"home" primary:NO size:14];
        if(!_sensitive && _decoder) [self chip:line text:_nine?@"26 键":@"九键" action:_nine?@"full":@"nine" primary:NO size:15];
        [self chip:line text:@"表情" action:@"emoji" primary:NO size:15];
        [self chip:line text:@"←" action:@"left" primary:NO size:18];
        [self chip:line text:@"→" action:@"right" primary:NO size:18];
        if(!_sensitive)[self chip:line text:_private?@"隐私中":@"设置" action:@"settings" primary:_private size:15];
        [self chip:line text:@"收起" action:@"hide" primary:NO size:15];
    }
    UIButton *enter=(UIButton *)[_body viewWithTag:431];
    [enter setTitle:[self enterLabel] forState:UIControlStateNormal];
}
- (void)render { [self renderStrip];[self renderKeys]; }

- (void)insert:(NSString *)value associate:(BOOL)associate {
    if(!value.length)return;
    if(associate && !_private && !_sensitive && !_noSuggestions) {
        for(NSUInteger i=0;i<value.length;++i) {
            unichar ch=[value characterAtIndex:i];
            if(ch<0x3400 || ch>0x9fff){associate=NO;break;}
        }
        if(associate) {
            _previous+=value.UTF8String;
            if(_previous.size()>12)_previous.erase(0,_previous.size()-12);
        }else _previous.clear();
    }else _previous.clear();
    [self.textDocumentProxy insertText:value];
}
- (void)choose:(size_t)i {
    if(i>=_choices.size())return;
    auto w=_choices[i];
    if(!_private && !_sensitive && w.used==_code.size() && i>0)
        _decoder->remember(_code,w.text);
    _code.erase(0,w.used);_filter.clear();
    [self insert:stringOf(w.text) associate:YES];
    if(_page==YYExpand){_page=YYType;[self render];}else [self renderStrip];
}
- (void)raw {
    NSString *s=stringOf(_code);[self reset];[self insert:s associate:NO];[self render];
}
- (void)accept {
    while(!_code.empty() && !_choices.empty())[self choose:0];
    if(!_code.empty())[self raw];
}
- (void)deleteOne {
    if(!_code.empty()) {
        _code.pop_back();_filter.clear();[self renderStrip];
    }else{
        if(!_previous.empty()){_previous.clear();[self renderStrip];}
        [self.textDocumentProxy deleteBackward];
    }
}
- (void)beginDelete {
    [self stopDelete];[self deleteOne];
    __weak YuyanKeyboard *weakSelf=self;
    _repeater=[NSTimer scheduledTimerWithTimeInterval:.065 repeats:YES block:^(NSTimer *timer){
        if(weakSelf)[weakSelf deleteOne];else [timer invalidate];
    }];
    _repeater.fireDate=[NSDate dateWithTimeIntervalSinceNow:.43];
}
- (void)stopDelete { [_repeater invalidate];_repeater=nil; }
- (void)tap:(UIButton *)sender {
    NSString *key=sender.accessibilityIdentifier;
    if([key hasPrefix:@"type:"]) {
        NSString *s=[key substringFromIndex:5];
        if(_latin || !_decoder || _sensitive) {
            [self insert:s associate:NO];
            if(_upper && !_caps){_upper=NO;[self renderKeys];}
        }else if(_code.size()<48) {
            if(_code.empty()) _hour=[NSCalendar.currentCalendar component:NSCalendarUnitHour fromDate:NSDate.date];
            _code+=s.UTF8String;[self renderStrip];
        }
        return;
    }
    if([key hasPrefix:@"pick:"]){[self choose:(size_t)[key substringFromIndex:5].integerValue];return;}
    if([key hasPrefix:@"tone:"]){
        auto value=std::string([key substringFromIndex:5].UTF8String);
        _filter=_filter==value?"":value;[self render];return;
    }
    if([key hasPrefix:@"link:"]){[self insert:[key substringFromIndex:5] associate:YES];[self renderStrip];return;}
    if([key hasPrefix:@"literal:"]){[self accept];[self insert:[key substringFromIndex:8] associate:NO];[self renderStrip];return;}
    if([key isEqualToString:@"space"]){
        if(!_choices.empty())[self choose:0];
        else if(!_code.empty())[self raw];
        else {[self insert:@" " associate:NO];[self renderStrip];}
        return;
    }
    if([key isEqualToString:@"enter"]){
        if(!_code.empty()){if(_nine)[self accept];else [self raw];}
        else {[self insert:@"\n" associate:NO];[self renderStrip];}
        return;
    }
    if([key isEqualToString:@"accept"]){[self accept];return;}
    if([key isEqualToString:@"raw"]){[self raw];return;}
    if([key isEqualToString:@"clear"]){[self reset];[self render];return;}
    if([key isEqualToString:@"unfilter"]){_filter.clear();[self render];return;}
    if([key isEqualToString:@"more"]){_page=_page==YYExpand?YYType:YYExpand;[self render];return;}
    if([key isEqualToString:@"split"]){
        for(size_t i=0;i<_choices.size();++i) {
            if(_choices[i].used<_code.size() && _choices[i].text.size()==3){[self choose:i];return;}
        }
        if(!_code.empty())[self accept];else [self insert:@"'" associate:NO];
        return;
    }
    if([key isEqualToString:@"shift"]) {
        BOOL twice=_upper && _lastShift && -[_lastShift timeIntervalSinceNow]<.38;
        _caps=twice;_upper=_caps || !_upper;_lastShift=NSDate.date;[self renderKeys];return;
    }
    if([key isEqualToString:@"hide"]){[self dismissKeyboard];return;}
    [self accept];[self reset];
    NSUserDefaults *prefs=NSUserDefaults.standardUserDefaults;
    if([key isEqualToString:@"lang"]){_latin=_sensitive || !_decoder || !_latin;_caps=_upper=NO;_page=YYType;}
    else if([key isEqualToString:@"num"])_page=YYNumber;
    else if([key isEqualToString:@"mark"])_page=YYSymbol;
    else if([key isEqualToString:@"emoji"])_page=YYEmoji;
    else if([key isEqualToString:@"settings"])_page=_page==YYSettings?YYType:YYSettings;
    else if([key isEqualToString:@"left"] || [key isEqualToString:@"right"]) {
        [self.textDocumentProxy adjustTextPositionByCharacterOffset:[key isEqualToString:@"left"]?-1:1];
    }else if([key isEqualToString:@"nine"] || [key isEqualToString:@"full"]){
        _nine=[key isEqualToString:@"nine"];_latin=_sensitive || !_decoder;_page=YYType;
        [prefs setBool:_nine forKey:@"nine"];
    }else if([key isEqualToString:@"privacy"]){
        _private=!_private;[prefs setBool:_private forKey:@"private"];if(_decoder)_decoder->forget();
    }else if([key isEqualToString:@"suggest"]){
        _noSuggestions=!_noSuggestions;[prefs setBool:_noSuggestions forKey:@"noSuggestions"];
    }else if([key isEqualToString:@"large"]){
        _large=!_large;[prefs setBool:_large forKey:@"large"];[self.view setNeedsLayout];
    }else if([key isEqualToString:@"forget"]){
        if(_decoder)_decoder->forget();_page=YYType;
    }else _page=YYType;
    [self render];
}
@end
