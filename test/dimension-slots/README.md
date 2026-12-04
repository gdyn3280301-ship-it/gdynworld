# 自定义维度预留槽原型

这个测试数据包用两个固定 ID 验证预留槽方案。`gdynworld_test:slot_01` 生成苔藓平地，`gdynworld_test:slot_02` 生成红沙平地。两个槽都用原版平坦地形生成器。

把此目录作为数据包加入测试世界，在世界加载时注册这两个 ID。可以分别用下面的命令进入。

```mcfunction
/execute in gdynworld_test:slot_01 run tp @s 0 -58 0
/execute in gdynworld_test:slot_02 run tp @s 0 -58 0
```

脚本替换槽的生成逻辑、热重载和已生成区块的处理仍依赖核心接口。此原型没有安装进现有存档。
