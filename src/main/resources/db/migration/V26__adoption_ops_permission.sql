INSERT INTO sys_menu(menu_name,parent_id,order_num,path,menu_type,visible,status,perms)
VALUES('领养与用户查询',0,20,'','F','0','0','adoption:read');
INSERT INTO sys_role_menu(role_id,menu_id)
SELECT 1, menu_id FROM sys_menu WHERE perms='adoption:read';
