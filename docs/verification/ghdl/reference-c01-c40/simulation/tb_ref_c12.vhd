-- Expected values from the reference circuit's own nets, not from P8B.
library ieee; use ieee.std_logic_1164.all;
entity tb_ref_c12 is end entity;
architecture sim of tb_ref_c12 is
  signal in_a : std_logic := '0';
  signal in_b : std_logic := '0';
  signal out_z : std_logic;
  signal out_z1 : std_logic;
begin
  dut : entity work.ref_c12 port map (in_a => in_a, in_b => in_b, out_z => out_z, out_z1 => out_z1);
  process begin
    in_a <= '0'; in_b <= '0'; wait for 1 ns;
    assert out_z = '0' report "ref_c12: inputs 00 output out_z expected 0" severity failure;
    assert out_z1 = '0' report "ref_c12: inputs 00 output out_z1 expected 0" severity failure;
    in_a <= '0'; in_b <= '1'; wait for 1 ns;
    assert out_z = '0' report "ref_c12: inputs 01 output out_z expected 0" severity failure;
    assert out_z1 = '0' report "ref_c12: inputs 01 output out_z1 expected 0" severity failure;
    in_a <= '1'; in_b <= '0'; wait for 1 ns;
    assert out_z = '0' report "ref_c12: inputs 10 output out_z expected 0" severity failure;
    assert out_z1 = '0' report "ref_c12: inputs 10 output out_z1 expected 0" severity failure;
    in_a <= '1'; in_b <= '1'; wait for 1 ns;
    assert out_z = '1' report "ref_c12: inputs 11 output out_z expected 1" severity failure;
    assert out_z1 = '1' report "ref_c12: inputs 11 output out_z1 expected 1" severity failure;
    report "PASS ref_c12: 4 combinations" severity note;
    wait;
  end process;
end architecture;
