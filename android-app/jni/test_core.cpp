// 桌面端测试：跟手机 App 跑的是同一份 xiaodou_core.h
#include <cstdio>
#include <string>
#include <vector>
#include "xiaodou_core.h"

int main(int argc, char ** argv) {
    if (argc < 3) { printf("usage: %s model.gguf prompt\n", argv[0]); return 1; }
    XiaodouModel * m = xd_load(argv[1], 2, 1024);
    if (!m) { printf("load failed\n"); return 2; }

    std::string prompt =
        "<|im_start|>system\n你叫小豆，一个爱玩梗的网友。说话自然、接地气，喜欢用网络热梗，但不会硬凑。<|im_end|>\n"
        "<|im_start|>user\n" + std::string(argv[2]) + "<|im_end|>\n<|im_start|>assistant\n";

    printf("--- reply ---\n");
    fflush(stdout);
    std::string out = xd_chat(m, prompt, 120, 0.45f, 0.9f, 40, [](const std::string & s) {
        printf("%s", s.c_str());
        fflush(stdout);
    });
    printf("\n--- end (%zu chars) ---\n", out.size());
    xd_free(m);
    return 0;
}
