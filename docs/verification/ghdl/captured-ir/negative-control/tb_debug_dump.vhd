-- Expected values from the unbroken IR, not from P8B.
library ieee; use ieee.std_logic_1164.all;
entity tb_debug_dump is end entity;
architecture sim of tb_debug_dump is
  signal in_a : std_logic := '0';
  signal in_b : std_logic := '0';
  signal out_z : std_logic;
begin
  dut : entity work.debug_dump port map (in_a => in_a, in_b => in_b, out_z => out_z);
  process begin
    in_a <= '0'; in_b <= '0'; wait for 1 ns;
    assert out_z = '0' report "debug_dump: inputs 00 output out_z expected 0" severity failure;
    in_a <= '0'; in_b <= '1'; wait for 1 ns;
    assert out_z = '0' report "debug_dump: inputs 01 output out_z expected 0" severity failure;
    in_a <= '1'; in_b <= '0'; wait for 1 ns;
    assert out_z = '0' report "debug_dump: inputs 10 output out_z expected 0" severity failure;
    in_a <= '1'; in_b <= '1'; wait for 1 ns;
    assert out_z = '1' report "debug_dump: inputs 11 output out_z expected 1" severity failure;
    report "PASS debug_dump: 4 combinations" severity note;
    wait;
  end process;
end architecture;
