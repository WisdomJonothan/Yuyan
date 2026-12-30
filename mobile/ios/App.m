#import <UIKit/UIKit.h>

@interface Home : UIViewController
@end
@implementation Home
- (UILabel *)line:(NSString *)text style:(UIFontTextStyle)style shade:(UIColor *)shade {
    UILabel *v=[UILabel new];
    v.numberOfLines=0;
    v.font=[UIFont preferredFontForTextStyle:style];
    v.adjustsFontForContentSizeCategory=YES;
    v.text=text;
    v.textColor=shade;
    return v;
}
- (UIView *)card:(NSArray<UIView *> *)children {
    UIStackView *stack=[[UIStackView alloc] initWithArrangedSubviews:children];
    stack.axis=UILayoutConstraintAxisVertical;
    stack.spacing=12;
    stack.layoutMarginsRelativeArrangement=YES;
    stack.layoutMargins=UIEdgeInsetsMake(18,16,18,16);
    stack.backgroundColor=UIColor.secondarySystemGroupedBackgroundColor;
    stack.layer.cornerRadius=18;
    return stack;
}
- (void)viewDidLoad {
    [super viewDidLoad];
    self.view.backgroundColor=UIColor.systemGroupedBackgroundColor;
    UIScrollView *scroll=[UIScrollView new];
    scroll.translatesAutoresizingMaskIntoConstraints=NO;
    scroll.keyboardDismissMode=UIScrollViewKeyboardDismissModeOnDrag;
    [self.view addSubview:scroll];
    UIStackView *body=[UIStackView new];
    body.translatesAutoresizingMaskIntoConstraints=NO;body.spacing=16;body.axis=UILayoutConstraintAxisVertical;
    [scroll addSubview:body];
    UILayoutGuide *guide=self.view.safeAreaLayoutGuide;
    [NSLayoutConstraint activateConstraints:@[
        [scroll.topAnchor constraintEqualToAnchor:guide.topAnchor],
        [scroll.leadingAnchor constraintEqualToAnchor:guide.leadingAnchor],
        [scroll.trailingAnchor constraintEqualToAnchor:guide.trailingAnchor],
        [scroll.bottomAnchor constraintEqualToAnchor:self.view.keyboardLayoutGuide.topAnchor],
        [body.leadingAnchor constraintEqualToAnchor:scroll.contentLayoutGuide.leadingAnchor constant:18],
        [body.trailingAnchor constraintEqualToAnchor:scroll.contentLayoutGuide.trailingAnchor constant:-18],
        [body.topAnchor constraintEqualToAnchor:scroll.contentLayoutGuide.topAnchor constant:28],
        [body.bottomAnchor constraintEqualToAnchor:scroll.contentLayoutGuide.bottomAnchor constant:-24],
        [body.widthAnchor constraintEqualToAnchor:scroll.frameLayoutGuide.widthAnchor constant:-36]
    ]];
    UIImageView *icon=[[UIImageView alloc]initWithImage:[UIImage imageNamed:@"Swallow"]];
    icon.layer.cornerRadius=15;icon.clipsToBounds=YES;
    [icon.widthAnchor constraintEqualToConstant:62].active=YES;
    [icon.heightAnchor constraintEqualToConstant:62].active=YES;
    UIStackView *brand=[[UIStackView alloc]initWithArrangedSubviews:@[
        [self line:@"语燕拼音" style:UIFontTextStyleTitle1 shade:UIColor.labelColor],
        [self line:@"九键与 26 键  ·  本地输入" style:UIFontTextStyleSubheadline shade:UIColor.secondaryLabelColor]]];
    brand.axis=UILayoutConstraintAxisVertical;brand.spacing=3;
    UIStackView *header=[[UIStackView alloc]initWithArrangedSubviews:@[icon,brand]];
    header.spacing=14;header.alignment=UIStackViewAlignmentCenter;
    [body addArrangedSubview:header];
    UIButtonConfiguration *cfg=[UIButtonConfiguration filledButtonConfiguration];
    cfg.title=@"打开语燕设置";
    cfg.baseBackgroundColor=[UIColor colorWithRed:.02 green:.45 blue:.41 alpha:1];
    cfg.cornerStyle=UIButtonConfigurationCornerStyleLarge;
    UIButton *open=[UIButton buttonWithConfiguration:cfg primaryAction:nil];
    [open.heightAnchor constraintGreaterThanOrEqualToConstant:46].active=YES;
    [open addTarget:self action:@selector(settings) forControlEvents:UIControlEventTouchUpInside];
    [body addArrangedSubview:[self card:@[
        [self line:@"启用键盘" style:UIFontTextStyleHeadline shade:UIColor.labelColor],
        [self line:@"1   在系统设置中打开「通用 → 键盘 → 键盘 → 添加新键盘」，选择语燕拼音。" style:UIFontTextStyleBody shade:UIColor.labelColor],
        [self line:@"2   点下方试打框，长按地球键切换到语燕。无需开启「允许完全访问」。" style:UIFontTextStyleBody shade:UIColor.labelColor],
        open]]];
    UITextField *test=[UITextField new];
    test.borderStyle=UITextBorderStyleRoundedRect;
    test.clearButtonMode=UITextFieldViewModeWhileEditing;
    test.placeholder=@"点此试打";
    test.font=[UIFont preferredFontForTextStyle:UIFontTextStyleTitle3];
    test.adjustsFontForContentSizeCategory=YES;
    [test.heightAnchor constraintGreaterThanOrEqualToConstant:50].active=YES;
    [body addArrangedSubview:[self card:@[
        [self line:@"试一试「你好」" style:UIFontTextStyleHeadline shade:UIColor.labelColor],
        [self line:@"26 键输入 nihao，九键输入 64426，按空格选词。可在键盘左上角切换布局。" style:UIFontTextStyleSubheadline shade:UIColor.secondaryLabelColor],
        test]]];
    [body addArrangedSubview:[self card:@[
        [self line:@"使用技巧" style:UIFontTextStyleHeadline shade:UIColor.labelColor],
        [self line:@"• 九键输入 92626，点 zao 或 wan 在「早安」和「晚安」间选。可接着点下一个音节，点 ↶ 撤回一步。\n• 26 键输入 xian，依次点 xi 和 an 选「西安」。点 ⌄ 展开候选，点 × 清空拼音。\n• 打错中间一个键时，左右滑空格移动拼音光标，删除后重新输入。没有拼音时可移动正文光标。\n• 打开键盘「设置」，点选「烟汀」的茶灰绢本、「丹阙」的灰绛山水、「星轨」的像素夜空或「竹笺」的水墨青竹。也可以调整键盘高度和关闭联想。" style:UIFontTextStyleBody shade:UIColor.labelColor]]]];
    [body addArrangedSubview:[self card:@[
        [self line:@"聊天少按几次" style:UIFontTextStyleHeadline shade:UIColor.labelColor],
        [self line:@"试试输入 srkl 或九键 7755，找「生日快乐」。也可以打第一个字的全拼，再打其余字的首字母。拼音栏最多显示两条带「续」的短句，点选才会输入。隐私模式下不显示，也可以在键盘设置里关闭「短句」。" style:UIFontTextStyleBody shade:UIColor.labelColor]]]];
    [body addArrangedSubview:[self card:@[
        [self line:@"一次修改多处" style:UIFontTextStyleHeadline shade:UIColor.labelColor],
        [self line:@"• 点 ⌄ 展开长句，翻页查看与首选不同的字。\n• 点「纠错」或候选旁的「改」。选中一个字，换字、换相邻词或切换九键读音。\n• 点「联改」预览多处修改，着色的字会一起替换。点「撤销」退回上一步。点「上屏」直接输入，点「完成」先保留修改。" style:UIFontTextStyleBody shade:UIColor.labelColor]]]];
    [body addArrangedSubview:[self card:@[
        [self line:@"让常用名字出现在整句里" style:UIFontTextStyleHeadline shade:UIColor.labelColor],
        [self line:@"• 在键盘「设置 → 词库与学习」开启个人学习。纠错时点名字的第一个字，点「记词」，再点最后一个字，确认要记的词。\n• 单独用全拼选过一次的短词会出现在备选句里。点选两次或主动记词，遇到相同读音时优先显示。点「还原」可恢复原来的候选。\n• 还可单独打开科技、办公或工程词库。试试输入 sdxx 或九键 7399 选「深度学习」。" style:UIFontTextStyleBody shade:UIColor.labelColor]]]];
    [body addArrangedSubview:[self line:@"个人学习默认关闭。开启后仅在本机保存最多 256 个主动点选或记住的 2–6 字词、输入码、全拼读音和确认状态。关闭后保留记录。可在「管理已学词」逐条忘记，也可全部清除。隐私模式清除会话记忆，暂停联想和个人学习，不使用已存词。键盘不读取宿主文档或剪贴板。" style:UIFontTextStyleFootnote shade:UIColor.secondaryLabelColor]];
    UIButton *notice=[UIButton buttonWithType:UIButtonTypeSystem];
    [notice setTitle:@"开源许可与致谢" forState:UIControlStateNormal];
    [notice addTarget:self action:@selector(notice) forControlEvents:UIControlEventTouchUpInside];
    [body addArrangedSubview:notice];
}
- (void)notice {
    UIViewController *vc=[UIViewController new];vc.title=@"开源许可与致谢";
    vc.navigationItem.rightBarButtonItem=[[UIBarButtonItem alloc]initWithBarButtonSystemItem:UIBarButtonSystemItemDone target:self action:@selector(closeNotice)];
    UITextView *text=[UITextView new];
    text.editable=NO;text.font=[UIFont preferredFontForTextStyle:UIFontTextStyleFootnote];
    text.textContainerInset=UIEdgeInsetsMake(16,14,20,14);
    NSMutableString *licenses=[NSMutableString string];
    for(NSString *file in @[@"NOTICE.txt",@"LICENSE.txt",@"Apache-2.0.txt"]) {
        NSString *path=[NSBundle.mainBundle pathForResource:file ofType:nil];
        if(path)[licenses appendFormat:@"%@\n\n",[NSString stringWithContentsOfFile:path encoding:NSUTF8StringEncoding error:nil] ?: @""];
    }
    text.text=licenses;
    vc.view=text;
    [self presentViewController:[[UINavigationController alloc]initWithRootViewController:vc] animated:YES completion:nil];
}
- (void)closeNotice { [self dismissViewControllerAnimated:YES completion:nil]; }
- (void)settings {
    [UIApplication.sharedApplication openURL:[NSURL URLWithString:UIApplicationOpenSettingsURLString]
                                    options:@{} completionHandler:nil];
}
@end

@interface Scene : UIResponder <UIWindowSceneDelegate>
@property(nonatomic,strong) UIWindow *window;
@end
@implementation Scene
- (void)scene:(UIScene *)scene willConnectToSession:(UISceneSession *)session options:(UISceneConnectionOptions *)options {
    self.window=[[UIWindow alloc]initWithWindowScene:(UIWindowScene *)scene];
    self.window.rootViewController=[Home new];
    [self.window makeKeyAndVisible];
}
@end
@interface App : UIResponder <UIApplicationDelegate>
@end
@implementation App
@end
int main(int argc,char *argv[]){
    @autoreleasepool { return UIApplicationMain(argc,argv,nil,NSStringFromClass(App.class)); }
}
